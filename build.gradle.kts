plugins {
    kotlin("jvm") version "2.5.0"
    kotlin("plugin.serialization") version "2.5.0"
}

group = "rumb"
version = "0.1"

kotlin { jvmToolchain(21) }

dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    // Хранилище — git-репозиторий (каждое изменение — коммит)
    implementation("org.eclipse.jgit:org.eclipse.jgit:7.8.1.202611041320-r")
    testImplementation(kotlin("test"))
}

tasks.test {
    // тесты не трогают настоящие ~/.config/rumb, ~/.local/share/rumb, ~/.cache/rumb (там токены и данные автора)
    val xdg = layout.buildDirectory.dir("test-xdg").get().asFile
    environment("XDG_CONFIG_HOME", "$xdg/config"); environment("XDG_DATA_HOME", "$xdg/data")
    environment("XDG_CACHE_HOME", "$xdg/cache"); environment("XDG_STATE_HOME", "$xdg/state")

    useJUnitPlatform()
    maxHeapSize = "1g"
    // Опытный импорт настоящего архива: ./gradlew :model:test -PrefImport=<папка OSM> (данные — в tmp/)
    (findProperty("refImport") as String?)?.let {
        systemProperty("osmand.refImport", it)
        systemProperty("osmand.refImportOut", "${rootDir}/../tmp/ref-import")
        outputs.upToDateWhen { false }
    }
}

// «Был тут» по настоящему хранилищу — только по запросу: -PvisitsStore=<папка>
tasks.test {
    (findProperty("visitsStore") as String?)?.let {
        systemProperty("osmand.visitsStore", it)
        outputs.upToDateWhen { false }
        testLogging { showStandardStreams = true }
    }
}
