import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Each build says which release it is and which commit, and counts up, so Android won't quietly replace a newer build
// with an older one.
fun git(vararg args: String): String? = runCatching {
    providers.exec { commandLine("git", *args) }.standardOutput.asText.get().trim()
}.getOrNull()?.takeIf { it.isNotEmpty() }

android {
    namespace = "com.example.mattermost"
    compileSdk = 35

    defaultConfig {
        applicationId = "de.kitctf.chat"
        minSdk = 24
        targetSdk = 35
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Above any version code the official Mattermost app has had, including its per-ABI builds (up to 8,000,000
        // plus its own number), so that this app can replace KITCTF Chat in place.
        versionCode = 10_000_000 + (git("rev-list", "--count", "HEAD")?.toIntOrNull() ?: 1)
        // The release's own version, the tag without its v, which is what Obtainium and Android's app info compare
        // and show. Between tags it says how far on the build is, such as 0.1.44-3-gc2e5fcd.
        versionName = (git("describe", "--tags", "--match", "v[0-9]*")?.removePrefix("v")
            ?: "0.0.0-" + (git("rev-parse", "--short", "HEAD") ?: "unknown"))
        buildConfigField("String", "COMMIT", "\"" + (git("rev-parse", "--short", "HEAD") ?: "unknown") + "\"")
        buildConfigField("String", "DEFAULT_SERVER", "\"https://chat.kitctf.de\"")
        // A build for trying changes against a local server: it may use plain HTTP to localhost and registers for
        // push without Firebase. Not the same as being debuggable, which the debug build no longer is.
        buildConfigField("boolean", "LOCAL_DEV", "false")
        // The Firebase project that delivers push notifications. The default is Mattermost's own, whose public
        // values are in its mobile app's google-services.json, so that the hosted push proxy, which sends with
        // that project's credentials, reaches this app too. Mattermost has rotated the key before; when new
        // installs stop getting a token ("API key expired"), take the current one from
        // github.com/mattermost/mattermost-mobile/blob/main/android/app/google-services.json. Set these Gradle
        // properties to use another project (its proxy must then send with that project's credentials).
        for ((property, field, default) in listOf(
            Triple("firebase.apiKey", "FIREBASE_API_KEY", "AIzaSyASRwdI3DKpyjt_gMbL1MpViI3BTHB9rFg"),
            Triple("firebase.appId", "FIREBASE_APP_ID", "1:184930218130:android:c7debfa7ea3f75a7"),
            Triple("firebase.projectId", "FIREBASE_PROJECT_ID", "api-7231322553409637977-752355"),
            Triple("firebase.senderId", "FIREBASE_SENDER_ID", "184930218130"),
        )) {
            buildConfigField("String", field, "\"" + (providers.gradleProperty(property).orNull ?: default) + "\"")
        }
    }

    // Release builds are signed with the key of the existing KITCTF Chat app when its details are given, which is
    // what lets Android install this app over that one. Pass them as Gradle properties (for example in
    // ~/.gradle/gradle.properties): release.keystore (a path), release.storePassword, release.keyAlias and
    // release.keyPassword. Without them the release APK is left unsigned.
    val releaseKeystore = providers.gradleProperty("release.keystore").orNull
    if (releaseKeystore != null) {
        signingConfigs.create("release") {
            storeFile = file(releaseKeystore)
            storePassword = providers.gradleProperty("release.storePassword").get()
            keyAlias = providers.gradleProperty("release.keyAlias").get()
            keyPassword = providers.gradleProperty("release.keyPassword").orElse(providers.gradleProperty("release.storePassword")).get()
        }
    }

    // The dev build is a release build that installs next to the real app: its own package (de.kitctf.chat.dev), its
    // own name and its own key, so it never replaces or conflicts with KITCTF Chat. It uses the key in the
    // dev.keystore, dev.storePassword, dev.keyAlias and dev.keyPassword Gradle properties, and Android's debug key
    // when they are missing.
    val devKeystore = providers.gradleProperty("dev.keystore").orNull
    signingConfigs.create("dev") {
        if (devKeystore != null) {
            storeFile = file(devKeystore)
            storePassword = providers.gradleProperty("dev.storePassword").get()
            keyAlias = providers.gradleProperty("dev.keyAlias").get()
            keyPassword = providers.gradleProperty("dev.keyPassword").orElse(providers.gradleProperty("dev.storePassword")).get()
        } else {
            initWith(signingConfigs.getByName("debug"))
        }
    }

    buildTypes {
        release {
            // Calls' WebRTC library is most of the APK: phones need only the ARM copies, not the emulator's x86.
            ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
        }
        if (releaseKeystore != null) release { signingConfig = signingConfigs.getByName("release") }
        create("dev") {
            initWith(getByName("release"))
            applicationIdSuffix = ".dev"
            versionNameSuffix = "-dev"
            signingConfig = signingConfigs.getByName("dev")
        }
        debug {
            // A separate app, so that a debug build installs next to the real one and has its own sign-in.
            applicationIdSuffix = ".debug"
            buildConfigField("String", "DEFAULT_SERVER", "\"http://localhost:8065\"")
            buildConfigField("boolean", "LOCAL_DEV", "true")
            // A debuggable app runs several times slower (every frame janks); this build is for trying changes, so it is not.
            isDebuggable = false
        }
        create("uiTest") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".uitest"
            isDebuggable = true
            // These tests use local services and do not register with Firebase.
            buildConfigField("String", "FIREBASE_APP_ID", "\"\"")
        }
    }
    // Instrumentation owns this app's data and can reset its session on a shared emulator.
    testBuildType = "uiTest"
    sourceSets.getByName("uiTest").setRoot("src/debug")
    installation {
        if (providers.gradleProperty("grantUiTestPermissions").isPresent) installOptions.add("-g")
    }

    // Compressed native libraries make a much smaller download; Android unpacks the one it needs on install.
    packaging { jniLibs { useLegacyPackaging = true } }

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
    implementation("io.getstream:stream-webrtc-android:1.3.10")
    implementation("androidx.exifinterface:exifinterface:1.3.6")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.commonmark:commonmark:0.31.0")
    implementation("androidx.media3:media3-exoplayer:1.6.1")
    implementation("androidx.media3:media3-ui:1.6.1")
    implementation("androidx.media3:media3-datasource-okhttp:1.6.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    androidTestImplementation(platform("androidx.compose:compose-bom:2025.05.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1")
    androidTestImplementation("androidx.test.espresso:espresso-intents:3.6.1")
    androidTestImplementation("androidx.test.espresso:espresso-web:3.6.1")
    androidTestImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.0")
    androidTestImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
}
