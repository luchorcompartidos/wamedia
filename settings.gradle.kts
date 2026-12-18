pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "WAMedia"
// wamedia-core: módulo reutilizable (escaneo, huellas, duplicados, acciones), sin pantallas.
// app: la app WAMedia, que usa el módulo.
include(":wamedia-core")
include(":app")
