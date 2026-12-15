plugins {
    id("com.android.application")
}

android {
    namespace = "es.tvabuela"
    compileSdk = 36

    defaultConfig {
        applicationId = "es.tvabuela"
        minSdk = 23          // Fire TV Stick (Fire OS 6+) y Xiaomi TV Stick
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
    }

    buildTypes {
        release {
            // Versión optimizada para el Fire TV: más pequeña y algo más rápida
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // De momento la APK "release" se firma con la clave de depuración para poder instalarla
            // directamente. Para publicarla en una tienda habría que crear una clave propia.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    // La lista de canales es la misma que usa el simulador web
    sourceSets.getByName("main").assets.srcDir("../../canales")
}

// El archivo sale como AchoTV-release.apk
base { archivesName = "AchoTV" }

dependencies {
    val media3 = "1.11.1"
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-exoplayer-hls:$media3")
    implementation("androidx.media3:media3-ui:$media3")
}
