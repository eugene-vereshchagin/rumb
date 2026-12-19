// Общее у rumb-desktop и rumb-android: формат данных и синхронизации (FORMAT.md) и его
// реализация — точки, треки, статусы, хранилище-git. Подключается соседней папкой:
// includeBuild("../rumb-core"), зависимость "rumb:rumb-core".
rootProject.name = "rumb-core"

pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
    }
}
