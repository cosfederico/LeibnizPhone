plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.leibnizphone"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.leibnizphone"
        minSdk = 29
        targetSdk = 36
        versionCode = 7
        versionName = "0.5.2"
    }

    signingConfigs {
        val keystore = providers.gradleProperty("leibnizphoneKeystore").orNull
        if (keystore != null) create("release") {
            storeFile = file(keystore)
            storePassword = providers.gradleProperty("leibnizphoneKeystorePassword").get()
            keyAlias = "leibnizphone"
            keyPassword = storePassword
        }
    }

    buildTypes {
        // The build for daily use: Compose is several times slower in a debuggable app.
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // The release key lives outside the repo; without it the build is signed with the local debug key.
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("com.journeyapps:zxing-android-embedded:4.3.0")
    testImplementation("junit:junit:4.13.2")
}
