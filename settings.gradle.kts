rootProject.name = "rumb-desktop"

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

// Формат данных и синхронизации, общий с rumb-android, — соседняя папка ../rumb-core
includeBuild("../rumb-core")

include(":osmand-bridge", ":app-desktop")
