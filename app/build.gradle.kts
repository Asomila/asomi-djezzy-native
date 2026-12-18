plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.asomi.djezzy"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.asomi.djezzy"
        minSdk = 24
        targetSdk = 34
        versionCode = 3
        versionName = "2.1.0"

        buildConfigField("String", "WORKER_BASE_URL", "\"https://asomi-djezzy.saiflamine777.workers.dev\"")
        buildConfigField("String", "DJEZZY_BASE_URL", "\"https://apim.djezzy.dz/mobile-api\"")
        buildConfigField("String", "DJEZZY_USER_AGENT", "\"MobileApp/3.0.7\"")
        buildConfigField("String", "DJEZZY_CLIENT_ID", "\"87pIExRhxBb3_wGsA5eSEfyATloa\"")
        buildConfigField("String", "DJEZZY_CLIENT_SECRET", "\"uf82p68Bgisp8Yg1Uz8Pf6_v1XYa\"")
        buildConfigField("String", "DEV_TELEGRAM", "\"@MN_SM\"")
    }

    signingConfigs {
        create("release") {
            val ksPath = System.getenv("KEYSTORE_FILE") ?: "release.keystore"
            val ksFile = file(ksPath)
            if (ksFile.exists()) {
                storeFile = ksFile
                storePassword = System.getenv("KEYSTORE_PASSWORD") ?: "asomiDjezzy2026"
                keyAlias = System.getenv("KEY_ALIAS") ?: "asomi_key"
                keyPassword = System.getenv("KEY_PASSWORD") ?: "asomiDjezzy2026"
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            isShrinkResources = false
            signingConfig = if (file(System.getenv("KEYSTORE_FILE") ?: "release.keystore").exists()) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
}
