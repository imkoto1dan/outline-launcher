plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.example.outline"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.example.outline"
        minSdk = 26
        targetSdk = 35
        versionCode = (System.getenv("BITRISE_BUILD_NUMBER") ?: "1").toInt()
        versionName = "1.0"
        resourceConfigurations += listOf("en") // drop unused translations
    }

    // A fixed signing key so new builds can update the installed app
    signingConfigs {
        create("outline") {
            storeFile = file("outline.keystore")
            storePassword = "outline123"
            keyAlias = "outline"
            keyPassword = "outline123"
            storeType = "pkcs12"
        }
    }
    buildTypes {
        getByName("debug") { signingConfig = signingConfigs.getByName("outline") }
        getByName("release") {
            isMinifyEnabled = true      // shrink and speed up the code
            isShrinkResources = true    // remove unused resources and icons
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("outline")
        }
    }

    buildFeatures { compose = true }
    lint { checkReleaseBuilds = false }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    val bom = platform("androidx.compose:compose-bom:2024.09.00")
    implementation(bom)
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.6")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
}
