import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Read signing credentials from local.properties (never commit that file).
// Falls back to environment variables for CI.
private fun localProp(key: String): String? {
    val f = rootProject.file("local.properties")
    if (!f.exists()) return null
    val props = Properties()
    f.inputStream().use { props.load(it) }
    return props.getProperty(key)
}

android {
    namespace = "com.talkiwalkie"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.talkiwalkie"
        minSdk = 26
        targetSdk = 36
        versionCode = 5
        versionName = "1.2.1"
    }

    signingConfigs {
        create("release") {
            storeFile = file("../talkiwalkie-release.keystore")
            storePassword = localProp("KEYSTORE_PASS") ?: System.getenv("KEYSTORE_PASS")
            keyAlias    = localProp("KEY_ALIAS")    ?: System.getenv("KEY_ALIAS")
            keyPassword = localProp("KEY_PASS")     ?: System.getenv("KEY_PASS")
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            isDebuggable = true
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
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
        viewBinding = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.constraintlayout:constraintlayout:2.1.4")
    implementation("androidx.fragment:fragment-ktx:1.8.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.6")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    testImplementation("junit:junit:4.13.2")
}
