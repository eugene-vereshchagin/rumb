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
    runtimeOnly("org.lwjgl:lwjgl::$lwjglNatives")
    runtimeOnly("org.lwjgl:lwjgl-opengl::$lwjglNatives")
}

dependencies {
    testImplementation(kotlin("test"))
}

tasks.test { useJUnitPlatform() }

// Сетевая проверка скачивания карты — только по запросу: -PnetTest=<папка>
tasks.test {
    (findProperty("netTest") as String?)?.let {
        systemProperty("osmand.netTest", it)
        outputs.upToDateWhen { false }
    }
}
