rootProject.name = "rumb"

pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
        google()
    }
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
        google()
    }
}

// Ядро: формат данных и синхронизации, общее с Android-форком (он подключает ту же папку core/)
includeBuild("core")

include(":osmand-bridge", ":app-desktop")
