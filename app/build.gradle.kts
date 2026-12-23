import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    // Firebase Crashlytics, full edition only (see dependencies and googleServices below).
    alias(libs.plugins.google.services)
    alias(libs.plugins.firebase.crashlytics)
}

// boAt account login (full edition): server and app key come from local.properties, never from
// this file, so the key isn't checked in. Missing values build fine; the login screen then says so.
val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun localProp(name: String) = (localProps.getProperty(name) ?: "").replace("\\", "\\\\").replace("\"", "\\\"")

// google-services.json lives in app/src/full/ (it only lists com.boat.cinehead). The lite edition
// has no Firebase, so a missing file must not stop its build.
googleServices {
    missingGoogleServicesStrategy = com.google.gms.googleservices.GoogleServicesPlugin.MissingGoogleServicesStrategy.IGNORE
}

android {
    namespace = "com.boat.cinehead"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.boat.cinehead"
        minSdk = 26
        targetSdk = 36
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Two editions from the same code, chosen at compile time, each with its own version:
    //   full - boAtCineHead: voice/chat, equalizer, search, sources, all quick launches
    //   lite - CineHead Lite: D-pad + OK, back/home, volume, previous/play-pause/next, sound modes,
    //          Netflix and YouTube. Its own package, so it installs beside the full app.
    flavorDimensions += "edition"
    productFlavors {
        create("full") {
            dimension = "edition"
            versionCode = 17
            versionName = "2.1"
            buildConfigField("boolean", "LITE", "false")
            // Phone-number + OTP login (boAt account), required before the remote can be used.
            buildConfigField("boolean", "LOGIN_REQUIRED", "true")
            buildConfigField("String", "AUTH_BASE_URL", "\"${localProp("boat.unifiedAuthBaseUrl")}\"")
            buildConfigField("String", "AUTH_API_KEY", "\"${localProp("boat.authApiKey")}\"")
        }
        create("lite") {
            dimension = "edition"
            applicationIdSuffix = ".lite"
            versionCode = 17
            versionName = "2.1"
            versionNameSuffix = "-lite"
            buildConfigField("boolean", "LITE", "true")
            buildConfigField("boolean", "LOGIN_REQUIRED", "false")
            buildConfigField("String", "AUTH_BASE_URL", "\"\"")
            buildConfigField("String", "AUTH_API_KEY", "\"\"")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    kotlinOptions {
        jvmTarget = "11"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.lifecycle.process)

    // Crash reports for the full edition only; CineLite ships without Firebase.
    "fullImplementation"(platform(libs.firebase.bom))
    "fullImplementation"(libs.firebase.crashlytics)

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
