// Ядро Rumb, общее у десктопа и Android-форка: формат данных и синхронизации (FORMAT.md) и его
// реализация — точки, треки, статусы, хранилище-git. Десктоп подключает его includeBuild("core"),
// форк — includeBuild("../rumb/core"); зависимость "rumb:rumb-core".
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
