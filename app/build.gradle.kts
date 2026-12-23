import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

// Firebase settings come from local.properties (gitignored). Without them the app uses sample pods.
val localProperties = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}

fun firebaseSetting(key: String): String = "\"${localProperties.getProperty("firebase.$key", "")}\""

// The release signing key: release.* in local.properties, or the RECONVENE_* environment variables on
// a build machine. The key file stays outside the repo. Without it the release build is left unsigned.
fun releaseSetting(key: String, environmentVariable: String): String? =
    localProperties.getProperty("release.$key") ?: System.getenv(environmentVariable)

val releaseStoreFile: String? = releaseSetting("storeFile", "RECONVENE_STORE_FILE")

android {
    namespace = "com.reconvene"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "com.reconvene"
        minSdk = 26
        targetSdk = 37
        versionCode = 2
        versionName = "1.1"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        buildConfigField("String", "FIREBASE_PROJECT_ID", firebaseSetting("projectId"))
        buildConfigField("String", "FIREBASE_APP_ID", firebaseSetting("appId"))
        buildConfigField("String", "FIREBASE_API_KEY", firebaseSetting("apiKey"))
        buildConfigField("String", "FIREBASE_WEB_CLIENT_ID", firebaseSetting("webClientId"))
    }

    signingConfigs {
        if (releaseStoreFile != null) {
            create("release") {
                storeFile = file(releaseStoreFile)
                storePassword = releaseSetting("storePassword", "RECONVENE_STORE_PASSWORD")
                keyAlias = releaseSetting("keyAlias", "RECONVENE_KEY_ALIAS")
                keyPassword = releaseSetting("keyPassword", "RECONVENE_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            if (releaseStoreFile != null) {
                signingConfig = signingConfigs.getByName("release")
            }
            // R8 shrinks, optimizes and renames the release build. Keep each build's
            // build/outputs/mapping/release/mapping.txt to read its crash traces.
            optimization {
                enable = true
            }
        }
        // A version anyone can try: the release build on sample pods and groups. It never gets the
        // Firebase settings, and its own id lets it sit next to the real app. Its texts are in src/demo.
        create("demo") {
            initWith(getByName("release"))
            matchingFallbacks += "release"
            applicationIdSuffix = ".demo"
            versionNameSuffix = "-demo"
            // Without a release key, this computer's debug key signs it, so it can still be installed.
            if (releaseStoreFile == null) signingConfig = signingConfigs.getByName("debug")
            listOf("PROJECT_ID", "APP_ID", "API_KEY", "WEB_CLIENT_ID").forEach { name ->
                buildConfigField("String", "FIREBASE_$name", "\"\"")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

room {
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.datastore.preferences)
    ksp(libs.androidx.room.compiler)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.firestore)
    implementation(libs.firebase.auth)
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services.auth)
    implementation(libs.googleid)
    implementation(libs.kotlinx.coroutines.play.services)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.espresso.accessibility)
    androidTestImplementation(libs.accessibility.test.framework)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.kotlinx.coroutines.test)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}