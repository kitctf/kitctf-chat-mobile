import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Each build says which commit it is, and counts up, so Android won't quietly replace a newer build with an older one.
fun git(vararg args: String): String? = runCatching {
    providers.exec { commandLine("git", *args) }.standardOutput.asText.get().trim()
}.getOrNull()?.takeIf { it.isNotEmpty() }

android {
    namespace = "com.example.mattermost"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.example.mattermost"
        minSdk = 24
        targetSdk = 35
        versionCode = git("rev-list", "--count", "HEAD")?.toIntOrNull() ?: 1
        versionName = "0.1.0-" + (git("rev-parse", "--short", "HEAD") ?: "unknown")
        buildConfigField("String", "DEFAULT_SERVER", "\"https://chat.kitctf.de\"")
        // The Firebase project that delivers push notifications. The server's push proxy must send with this
        // project's credentials. Without these the app still works; it just receives no notifications.
        for ((property, field) in listOf(
            "firebase.apiKey" to "FIREBASE_API_KEY",
            "firebase.appId" to "FIREBASE_APP_ID",
            "firebase.projectId" to "FIREBASE_PROJECT_ID",
            "firebase.senderId" to "FIREBASE_SENDER_ID",
        )) {
            buildConfigField("String", field, "\"" + (providers.gradleProperty(property).orNull ?: "") + "\"")
        }
    }

    buildTypes {
        debug {
            buildConfigField("String", "DEFAULT_SERVER", "\"http://localhost:8065\"")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.05.01"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.material3:material3")
    implementation("sh.calvin.reorderable:reorderable:2.5.1")
    implementation("androidx.fragment:fragment-ktx:1.8.5")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation(platform("com.google.firebase:firebase-bom:33.7.0"))
    implementation("com.google.firebase:firebase-messaging")
    implementation("androidx.exifinterface:exifinterface:1.3.6")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.commonmark:commonmark:0.31.0")
    implementation("androidx.media3:media3-exoplayer:1.6.1")
    implementation("androidx.media3:media3-ui:1.6.1")
    implementation("androidx.media3:media3-datasource-okhttp:1.6.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
