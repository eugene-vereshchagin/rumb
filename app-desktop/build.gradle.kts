import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import java.util.jar.Attributes
import java.util.jar.JarOutputStream
import java.util.jar.Manifest

plugins {
    kotlin("jvm")
    kotlin("plugin.compose")
    id("org.jetbrains.compose")
}

kotlin { jvmToolchain(21) }

dependencies {
    implementation("rumb:rumb-core")
    implementation(project(":osmand-bridge"))
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    implementation("org.eclipse.jgit:org.eclipse.jgit:7.8.1.202611041320-r")
    // файлы карт для телефона (.sqlitedb)
    implementation("org.xerial:sqlite-jdbc:3.50.3.0")
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation("org.jetbrains.compose.material:material-icons-extended-desktop:1.7.3")
    testImplementation(kotlin("test"))
    testImplementation(kotlin("reflect"))
    // тесты интерфейса (Compose, без окна) — JUnit 4 через vintage
    @OptIn(org.jetbrains.compose.ExperimentalComposeLibrary::class)
    testImplementation(compose.desktop.uiTestJUnit4)
    testRuntimeOnly("org.junit.vintage:junit-vintage-engine:5.11.4")
}

tasks.test {
    useJUnitPlatform()
    // тесты не трогают настоящие ~/.config/rumb, ~/.local/share/rumb, ~/.cache/rumb (там токены и данные автора)
    val xdg = layout.buildDirectory.dir("test-xdg").get().asFile
    environment("XDG_CONFIG_HOME", "$xdg/config"); environment("XDG_DATA_HOME", "$xdg/data")
    environment("XDG_CACHE_HOME", "$xdg/cache"); environment("XDG_STATE_HOME", "$xdg/state")
}

val isMac = System.getProperty("os.name").startsWith("Mac")
// ядро для системы, на которой идёт сборка (Windows собирается на Linux отдельно)
val platformDir = if (!isMac) "linux-x64" else if (System.getProperty("os.arch") == "aarch64") "macos-arm64" else "macos-x64"
val coreDir = "${rootDir}/third_party/osmand-core/$platformDir"
// Папка карт при первом запуске (дальше — из настроек): по умолчанию ~/.local/share/rumb/maps,
// другую можно задать -PmapsDir=<папка>.
val mapsDir = (findProperty("mapsDir") as String?)
// для замеров (bench и т. п.) — карты автора
val benchMapsDir = System.getProperty("user.home") + "/.local/share/rumb/maps"
val stylesDir = "${rootDir}/third_party/osmand-styles"
val iconsDir = "${rootDir}/third_party/osmand-icons"

// В установленное приложение: ядро OsmAnd (под ОС), стили и значки — ресурсами Compose
// (приложение находит их по compose.application.resources.dir, и при run — тоже).
val distResources = layout.buildDirectory.dir("dist-resources")
val prepareDistResources by tasks.registering(Sync::class) {
    into(distResources)
    from(coreDir) { into("$platformDir/osmand-core"); exclude("*.jar") }
    from(stylesDir) { into("common/styles") }
    from(iconsDir) { into("common/icons") }
    from("${rootDir}/NOTICE.md") { into("common") }
}
tasks.matching { it.name == "prepareAppResources" }.configureEach { dependsOn(prepareDistResources) }

// Версия: файл VERSION в корне («0.2.0-dev» — в работе, «0.2.0» — выпуск, docs/release.md).
// В сборке на GitHub к версии в работе добавляется коммит: 0.2.0-dev+1a2b3c4.
val rumbVersion: String = rootProject.file("VERSION").readText().trim().let { v ->
    val sha = System.getenv("GITHUB_SHA")?.take(7)
    if (v.contains('-') && sha != null) "$v+$sha" else v
}
tasks.named<Jar>("jar") { manifest { attributes("Implementation-Version" to rumbVersion) } }

// «О программе»: из чего собрано — build.properties внутри jar (читает diag/BuildInfo.kt)
val buildInfo by tasks.registering {
    val out = layout.buildDirectory.dir("build-info")
    // нет git (сборка из архива) — без коммита и даты
    fun git(vararg a: String) = providers.exec { workingDir = rootDir; commandLine("git", *a); isIgnoreExitValue = true }.standardOutput.asText.map { it.trim() }.orElse("")
    val lock = rootProject.file("scripts/third-party.lock").readLines()
        .mapNotNull { l -> Regex("""^(OSMAND_REV|CORE_\w+_ASSET)=(\S+)$""").find(l)?.destructured?.let { (k, v) -> k to v } }.toMap()
    val info = linkedMapOf("version" to rumbVersion, "commit" to git("rev-parse", "--short", "HEAD").get(), "date" to git("log", "-1", "--format=%cs").get()) + lock
    inputs.property("info", info)
    outputs.dir(out)
    doLast { out.get().file("build.properties").asFile.writeText(info.entries.joinToString("\n", postfix = "\n") { "${it.key}=${it.value}" }) }
}
sourceSets["main"].resources.srcDir(buildInfo)

compose.desktop {
    application {
        mainClass = "osmand.app.MainKt"
        // падение ядра (native): отчёт JVM. Путь — на машине пользователя, а не сборки: каталог
        // временных файлов, оттуда его забирает Diagnostics. На Windows — по умолчанию (рабочая папка).
        if (!System.getProperty("os.name").startsWith("Windows"))
            jvmArgs += listOf("-XX:ErrorFile=" + "/" + "tmp/rumb-hs_err_pid%p.log")
        jvmArgs += listOf("-Xmx2g")
        // Compose заново подписывает .dylib внутри jar, их сумма уже не та, что записана в LWJGL, —
        // без этого он пишет ложное «Incompatible Java and native library versions»
        if (isMac) jvmArgs += "-Dorg.lwjgl.util.NoHashChecks=true"
        if (mapsDir != null) jvmArgs += "-Dosmand.initialMapsDir=$mapsDir"
        (findProperty("skikoApi") as String?)?.let { jvmArgs += "-Dskiko.renderApi=$it" }
        (findProperty("jvmExtra") as String?)?.let { jvmArgs += it.split(" ") }
        nativeDistributions {
            // Windows — переносной zip: scripts/package-windows.sh (собирается на Linux); macOS — dmg: scripts/package-macos.sh (на Mac)
            targetFormats(TargetFormat.Deb)
            packageName = if (isMac) "Rumb" else "rumb"   // на Mac это имя видно: меню, Dock, запросы системы
            // номер — из файла VERSION (один на десктоп и телефон); jpackage понимает только X.Y.Z
            packageVersion = rumbVersion.substringBefore('-')
            description = "Rumb — свои точки и треки на офлайн-картах OsmAnd"
            vendor = "Rumb"
            licenseFile.set(project.file("../LICENSE"))
            appResourcesRootDir.set(distResources)
            modules("java.instrument", "java.management", "java.naming", "java.net.http", "java.sql", "jdk.unsupported", "java.security.jgss", "jdk.crypto.ec")
            macOS {
                bundleID = "io.github.eugene-vereshchagin.rumb"
                iconFile.set(rootProject.file("packaging/macos/rumb.icns"))
                // jpackage на macOS не берёт версии 0.x — настоящую пишет scripts/package-macos.sh
                packageVersion = "1.0.0"
                minimumSystemVersion = "12.1"
            }
            linux {
                iconFile.set(project.file("src/main/resources/icon/app.png"))
                shortcut = true
                menuGroup = "Education;Geography;"
                appCategory = "misc"
                debMaintainer = "rumb@users.noreply.github.com"
            }
        }
    }
}

// Замер без окна интерфейса: ./gradlew :app-desktop:bench
tasks.register<JavaExec>("bench") {
    group = "verification"
    mainClass.set("osmand.app.BenchKt")
    classpath = sourceSets["main"].runtimeClasspath
    jvmArgs("-Xmx1g", "-Dosmand.coreDir=$coreDir", "-Dosmand.mapsDir=${mapsDir ?: benchMapsDir}")
    (findProperty("benchZooms") as String?)?.let { systemProperty("bench.zooms", it) }
}

tasks.register<JavaExec>("threadCheck") {
    group = "verification"
    mainClass.set("osmand.app.ThreadCheckKt")
    classpath = sourceSets["main"].runtimeClasspath
    jvmArgs("-Xmx1g", "-Dosmand.coreDir=$coreDir", "-Dosmand.mapsDir=${mapsDir ?: benchMapsDir}", "-Dosmand.stylesDir=$stylesDir")
    (findProperty("checkWait") as String?)?.let { systemProperty("check.waitSec", it) }
    (findProperty("checkSize") as String?)?.let { systemProperty("check.size", it) }
    (findProperty("checkNoPan") as String?)?.let { systemProperty("check.noPan", it) }
    (findProperty("checkAt") as String?)?.let { systemProperty("check.at", it) }
    (findProperty("checkMinColors") as String?)?.let { systemProperty("check.minColors", it) }
}

// Опыты с ядром: ./gradlew :app-desktop:dev -PdevMain=osmand.app.dev.XxxKt --args=...
tasks.register<JavaExec>("dev") {
    group = "verification"
    mainClass.set((findProperty("devMain") as String?) ?: "osmand.app.ThreadCheckKt")
    classpath = sourceSets["main"].runtimeClasspath
    jvmArgs("-Xmx1g", "-Dosmand.coreDir=$coreDir", "-Dosmand.mapsDir=${mapsDir ?: benchMapsDir}", "-Dosmand.stylesDir=$stylesDir")
}

// Запуск — из копии своих jar: иначе пересборка, пока приложение открыто, перезаписывает
// их на месте, и открытое приложение падает на первом же не загруженном классе
// (NoClassDefFoundError). Хранятся три последние копии.
tasks.withType<JavaExec>().matching { it.name == "run" }.configureEach {
    val snapshots = layout.buildDirectory.dir("run-snapshots")
    val projectDir = rootDir
    doFirst {
        val root = snapshots.get().asFile
        root.listFiles()?.sortedByDescending { it.name }?.drop(2)?.forEach { it.deleteRecursively() }
        val dir = File(root, System.currentTimeMillis().toString()).apply { mkdirs() }
        classpath = files(classpath.files.map { f ->
            if (f.startsWith(projectDir) && f.path.contains("/build/libs/")) f.copyTo(File(dir, f.name)) else f
        })
    }
}

// Запускатель jpackage (JDK 21) падает при старте (SIGSEGV в setenv), если в rumb.cfg длинный
// список app.classpath (у нас ~100 jar, ~8.6 КБ). Обход: один jar с Class-Path в манифесте.
tasks.matching { it.name == "createDistributableImpl" }.configureEach {
    doLast {
        val app = layout.buildDirectory.dir("compose/binaries/main/app").get().asFile
            .listFiles()?.firstOrNull { it.isDirectory } ?: error("нет образа приложения")
        val appDir = listOf(File(app, "lib/app"), File(app, "app"), File(app, "Contents/app")).first { it.isDirectory }
        val cfg = appDir.listFiles { f -> f.name.endsWith(".cfg") }!!.single()
        val lines = cfg.readLines()
        val cp = lines.filter { it.startsWith("app.classpath=") }.map { it.substringAfter("=").substringAfter("\$APPDIR").trimStart('/', '\\') }
        if (cp.size <= 1) return@doLast
        val mf = Manifest().apply {
            mainAttributes[Attributes.Name.MANIFEST_VERSION] = "1.0"
            mainAttributes[Attributes.Name.CLASS_PATH] = cp.joinToString(" ") { it.replace('\\', '/').replace(" ", "%20") }
        }
        JarOutputStream(File(appDir, "rumb-classpath.jar").outputStream(), mf).close()
        val sep = if (File(app, "app").isDirectory) "\\" else "/"
        var put = false
        cfg.writeText(lines.mapNotNull { l ->
            if (!l.startsWith("app.classpath=")) l
            else if (!put) { put = true; "app.classpath=\$APPDIR${sep}rumb-classpath.jar" } else null
        }.joinToString(System.lineSeparator(), postfix = System.lineSeparator()))
    }
}

// Переносная сборка для Windows (собирается на Linux): jar-ы приложения — сюда,
// остальное (Java для Windows, ядро, ярлык, zip) — scripts/package-windows.sh.
val windowsLibs by tasks.registering(Sync::class) {
    from(tasks.named("jar"))
    from(configurations.named("runtimeClasspath"))
    into(layout.buildDirectory.dir("windows/lib"))
    // одинаковые имена у разных групп (runtime-desktop у androidx и compose) — к имени группу из кэша Gradle
    eachFile {
        val p = file.invariantSeparatorsPath
        if ("/files-2.1/" in p) name = p.substringAfter("/files-2.1/").substringBefore("/") + "-" + name
    }
}
