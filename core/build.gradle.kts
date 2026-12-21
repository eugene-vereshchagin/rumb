plugins {
    kotlin("jvm") version "2.5.0"
    kotlin("plugin.serialization") version "2.5.0"
}

group = "rumb"
version = "0.1"

// Совместимость с rumb-android: OsmAnd собирается Kotlin 2.1.20 и читает метаданные не новее 2.2,
// а D8 — байткод Java 17. Поэтому язык и API — 2.2, stdlib и kotlinx-serialization — того же
// поколения (иначе они потянут в Android новую stdlib, и Kotlin-код OsmAnd перестанет собираться).
kotlin {
    jvmToolchain(21)
    coreLibrariesVersion = "2.2.0"
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        apiVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_2_2)
        languageVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_2_2)
    }
}
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }

dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    // Чтение GPX — XmlPullParser: на Android встроен (rumb-android выкидывает из kxml2 org.xmlpull), на ПК — отсюда
    implementation("net.sf.kxml:kxml2:2.3.0")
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
    // Опытный импорт настоящего архива: ./gradlew -p core test -PrefImport=<папка OSM> (данные — в tmp/)
    (findProperty("refImport") as String?)?.let {
        systemProperty("osmand.refImport", it)
        systemProperty("osmand.refImportOut", "${rootDir}/../../tmp/ref-import")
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
