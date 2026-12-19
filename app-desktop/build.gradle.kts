import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    kotlin("jvm")
    kotlin("plugin.compose")
    id("org.jetbrains.compose")
}

kotlin { jvmToolchain(21) }

dependencies {
    implementation(project(":model"))
    implementation(project(":osmand-bridge"))
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    implementation("org.eclipse.jgit:org.eclipse.jgit:7.8.1.202611041320-r")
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

val coreDir = "${rootDir}/third_party/osmand-core/linux-x64"
// Папка карт при первом запуске (дальше — из настроек): по умолчанию ~/.local/share/rumb/maps,
// другую можно задать -PmapsDir=<папка>.
val mapsDir = (findProperty("mapsDir") as String?)
// для замеров (bench и т. п.) — карты автора
val benchMapsDir = System.getProperty("user.home") + "/.local/share/rumb/maps"
val stylesDir = "${rootDir}/third_party/osmand-styles"
val iconsDir = "${rootDir}/third_party/osmand-icons"

compose.desktop {
    application {
        mainClass = "osmand.app.MainKt"
        // падение ядра (native): отчёт JVM — в ~/.local/state/rumb, рядом с crash.log
        val stateDir = (System.getenv("XDG_STATE_HOME") ?: (System.getProperty("user.home") + "/.local/state")) + "/rumb"
        jvmArgs += listOf("-XX:ErrorFile=$stateDir/hs_err_pid%p.log")
        jvmArgs += listOf("-Xmx2g", "-Dosmand.coreDir=$coreDir", "-Dosmand.stylesDir=$stylesDir",
            "-Dosmand.iconsDir=$iconsDir")
        if (mapsDir != null) jvmArgs += "-Dosmand.initialMapsDir=$mapsDir"
        (findProperty("skikoApi") as String?)?.let { jvmArgs += "-Dskiko.renderApi=$it" }
        (findProperty("jvmExtra") as String?)?.let { jvmArgs += it.split(" ") }
        nativeDistributions {
            targetFormats(TargetFormat.Deb, TargetFormat.Msi, TargetFormat.Dmg)
            packageName = "rumb"
            packageVersion = "0.1.0"
            linux { iconFile.set(project.file("src/main/resources/icon/app.png")) }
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
