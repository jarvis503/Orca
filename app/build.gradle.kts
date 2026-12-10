plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.orca.browser"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.orca.browser"
        minSdk = 28
        targetSdk = 34
        versionCode = (project.findProperty("orcaVersionCode") as String?)?.toIntOrNull() ?: 1
        versionName = "0.9.0"

        ndk {
            abiFilters += listOf("armeabi-v7a", "arm64-v8a")
        }
    }

    signingConfigs {
        create("personal") {
            storeFile = rootProject.file("orca-personal.jks")
            storePassword = "orca-personal-key"
            keyAlias = "orca"
            keyPassword = "orca-personal-key"
        }
    }

    buildTypes {
        getByName("debug") {
            signingConfig = signingConfigs.getByName("personal")
        }
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.getByName("personal")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    // Only approved external library: enables WebViewCompat.addDocumentStartJavaScript.
    implementation("androidx.webkit:webkit:1.18.0")
}
