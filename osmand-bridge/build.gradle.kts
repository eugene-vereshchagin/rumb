plugins {
    kotlin("jvm")
}

kotlin { jvmToolchain(21) }

val lwjglVersion = "3.4.3"
val lwjglNatives = "natives-linux"

dependencies {
    // Java-обёртка нового ядра OsmAnd (SWIG); нативные .so лежат рядом, см. scripts/fetch-osmand-core.sh
    api(files("${rootDir}/third_party/osmand-core/linux-x64/OsmAndCore_jni.jar"))
    api(platform("org.lwjgl:lwjgl-bom:$lwjglVersion"))
    api("org.lwjgl:lwjgl")
    api("org.lwjgl:lwjgl-egl")
    api("org.lwjgl:lwjgl-opengl")
    api("org.lwjgl:lwjgl-glfw")
    runtimeOnly("org.lwjgl:lwjgl::$lwjglNatives")
    runtimeOnly("org.lwjgl:lwjgl-opengl::$lwjglNatives")
    // Windows: контекст OpenGL — скрытое окно GLFW (WGL), см. GlContext
    // и окна выбора файлов (NFD), см. SystemDialogs
    api("org.lwjgl:lwjgl-nfd")
    for (m in listOf("lwjgl", "lwjgl-opengl", "lwjgl-glfw", "lwjgl-nfd")) runtimeOnly("org.lwjgl:$m::natives-windows")

    // macOS: контекст — CGL; natives только при сборке на Mac (dmg собирается там же)
    if (System.getProperty("os.name").startsWith("Mac")) {
        val mac = if (System.getProperty("os.arch") == "aarch64") "natives-macos-arm64" else "natives-macos"
        for (m in listOf("lwjgl", "lwjgl-opengl")) runtimeOnly("org.lwjgl:$m::$mac")
    }

    // OsmAnd-java и OsmAnd-shared (поиск, позже маршруты): собираются отдельно —
    // scripts/build-osmand-java.sh → third_party/osmand-java. Kotlin и kotlinx берём
    // обычными зависимостями, чтобы Gradle выбрал одну (новую) версию на всё приложение.
    api(fileTree("${rootDir}/third_party/osmand-java") {
        include("*.jar")
        exclude("kotlin-stdlib*", "kotlinx-*", "annotations-*")
    })
    // карты из файлов .sqlitedb и .mbtiles
    implementation("org.xerial:sqlite-jdbc:3.50.3.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")
    implementation("org.jetbrains.kotlinx:kotlinx-datetime:0.6.0")
    implementation("org.jetbrains.kotlinx:kotlinx-io-core:0.7.0")
}

dependencies {
    testImplementation(kotlin("test"))
}

tasks.test {
    useJUnitPlatform()
    // тесты не трогают настоящие ~/.config/rumb, ~/.local/share/rumb, ~/.cache/rumb (там токены и данные автора)
    val xdg = layout.buildDirectory.dir("test-xdg").get().asFile
    environment("XDG_CONFIG_HOME", "$xdg/config"); environment("XDG_DATA_HOME", "$xdg/data")
    environment("XDG_CACHE_HOME", "$xdg/cache"); environment("XDG_STATE_HOME", "$xdg/state")
}

// Сетевая проверка скачивания карты — только по запросу: -PnetTest=<папка>
tasks.test {
    (findProperty("netTest") as String?)?.let {
        systemProperty("osmand.netTest", it)
        outputs.upToDateWhen { false }
    }
}

// Поиск по настоящим картам — только по запросу: -PsearchObf=<папка с .obf>
tasks.test {
    (findProperty("searchObf") as String?)?.let {
        systemProperty("osmand.searchObf", it)
        outputs.upToDateWhen { false }
        testLogging { showStandardStreams = true }
        maxHeapSize = "1g"
    }
}

// Высоты по настоящему файлу — только по запросу: -PgeotiffDir=<папка с Heightmap_*.tif>
tasks.test {
    (findProperty("geotiffDir") as String?)?.let {
        systemProperty("osmand.geotiffDir", it)
        systemProperty("osmand.coreDir", rootProject.file("third_party/osmand-core/linux-x64").absolutePath)
        outputs.upToDateWhen { false }
        testLogging { showStandardStreams = true }
    }
}

// Разбор regions.ocbf — только по запросу: -PregionsProbe=<папка>
tasks.test {
    (findProperty("routeProbe") as String?)?.let {
        systemProperty("osmand.routeProbe", it)
        outputs.upToDateWhen { false }
        testLogging { showStandardStreams = true }
        maxHeapSize = "3g"
    }
    (findProperty("regionsProbe") as String?)?.let {
        systemProperty("osmand.regionsProbe", it)
        outputs.upToDateWhen { false }
        testLogging { showStandardStreams = true }
    }
}
