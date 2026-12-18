plugins {
    kotlin("jvm")
    kotlin("plugin.serialization")
}

kotlin { jvmToolchain(21) }

dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    // Хранилище — git-репозиторий (каждое изменение — коммит)
    implementation("org.eclipse.jgit:org.eclipse.jgit:7.8.1.202611041320-r")
    testImplementation(kotlin("test"))
}

tasks.test {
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
