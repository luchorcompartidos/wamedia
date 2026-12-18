plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

// Módulo reutilizable: sin librerías y con minSdk 21 para poder sumarlo a otras apps
// (DiskCompare, DiskAlert, FotosCompare) aunque WAMedia pida Android 11+.
android {
    namespace = "com.luchor.wamedia.core"
    compileSdk = 35

    defaultConfig {
        minSdk = 21
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    lint {
        checkOnly += "NewApi"
        abortOnError = false
        checkReleaseBuilds = false
    }
}
