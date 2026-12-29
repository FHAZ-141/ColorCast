plugins {
    id("com.android.application")
}

providers.environmentVariable("EXT_DISPLAY_BUILD_DIR").orNull?.let { dir ->
    layout.buildDirectory.set(file(dir))
}

android {
    namespace = "com.fhaz.coloros.extdisplay"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.fhaz.coloros.extdisplay"
        minSdk = 34
        targetSdk = 35
        versionCode = 2
        versionName = "1.1.0"
    }

    buildFeatures {
        aidl = true
        buildConfig = true
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    compileOnly("de.robv.android.xposed:api:82")
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
}
