import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Version is read from version.properties (gitignored, bumped by the
// home android-release script) so release bumps don't dirty the tracked
// build.gradle.kts.
val versionProps = Properties().apply {
    val f = rootProject.file("version.properties")
    if (f.isFile) f.inputStream().use { load(it) }
}

// Machine-local build configuration: the signing keystore (see
// local.properties.example at the repo root). It lives at
// ~/.config/agent-messenger/local.properties so every checkout and
// worktree on the machine shares one file. The build fails without
// it rather than silently running on placeholder values.
val machineConfig = Properties().apply {
    val f = File(System.getProperty("user.home"), ".config/agent-messenger/local.properties")
    if (!f.isFile) {
        throw GradleException(
            "Missing machine-local build config: ${f.path}\n" +
                "Copy local.properties.example to that path and fill in real values."
        )
    }
    f.inputStream().use { load(it) }
}
fun machineConfigPath(key: String): File {
    val raw = machineConfig.getProperty(key)
        ?: throw GradleException(
            "Machine-local build config is missing required key: $key\n" +
                "See local.properties.example at the repo root."
        )
    val expanded = if (raw.startsWith("~")) {
        File(System.getProperty("user.home"), raw.drop(1).trimStart('/'))
    } else {
        File(raw)
    }
    if (!expanded.isFile) {
        throw GradleException(
            "Machine-local build config key $key points at a file that " +
                "does not exist: ${expanded.path}"
        )
    }
    return expanded
}
val debugKeystore = machineConfigPath("agentmessenger.debugKeystore")

android {
    testOptions {
        unitTests {
            isReturnDefaultValues = true
            isIncludeAndroidResources = true
        }
    }
    namespace = "com.connor.agentmessenger"
    compileSdk = 35
    buildToolsVersion = "35.0.0"

    defaultConfig {
        applicationId = "com.connor.agentmessenger"
        minSdk = 24
        targetSdk = 35
        versionCode = (versionProps.getProperty("versionCode") ?: "1").toInt()
        versionName = versionProps.getProperty("versionName") ?: "1"
        vectorDrawables { useSupportLibrary = true }

        // Content hash of the app source, passed by the release script
        // as -Papp.sourceHash. Baked into the APK so the release script
        // can verify the built APK matches the source it was invoked
        // against. Defaults to "dev" for local builds.
        buildConfigField(
            "String",
            "SOURCE_HASH",
            "\"SRCHASH:" + providers.gradleProperty("app.sourceHash").getOrElse("dev") + "\""
        )
    }

    signingConfigs {
        // Explicit debug signing from the machine-local config, so the
        // keystore (the install identity) is never a silent default.
        getByName("debug") {
            storeFile = debugKeystore
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("debug")
        }
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        // Desugared java.time for the API 24/25 minSdk floor.
        isCoreLibraryDesugaringEnabled = true
    }
    kotlinOptions { jvmTarget = "17" }

    buildFeatures { compose = true; buildConfig = true }
    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

dependencies {
    // Desugared java.time for the API 24/25 minSdk floor.
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")

    // Conscrypt ships Android native code: on the JVM it would shadow
    // Robolectric's bundled JVM conscrypt and every unit test fails to
    // load a JNI lib that does not exist there. Unit tests never exercise
    // the provider (the API 29+ gate in Tls.install keeps Robolectric's
    // emulated API 35 away from it), so keep it off the test classpath.
    configurations.matching { it.name.endsWith("UnitTestRuntimeClasspath") }
        .configureEach {
            exclude(group = "org.conscrypt", module = "conscrypt-android")
        }

    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-process:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.navigation:navigation-compose:2.8.5")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // HTTP client (REST + manual SSE parsing over the response stream).
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    // Modern TLS implementation for the API 24 floor: Android 7's platform
    // TLS stack cannot negotiate current ECDSA server certificates. The
    // provider is installed at app startup and paired with the bundled CA
    // roots; see data/Tls.kt and docs/bundled-tls-roots.md.
    implementation("org.conscrypt:conscrypt-android:2.10.0")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    // Markdown rendering for agent replies (Compose-native, Material 3).
    implementation("com.mikepenz:multiplatform-markdown-renderer-m3:0.27.0")

    // Inline image rendering for image URLs in replies.
    implementation("io.coil-kt:coil-compose:2.7.0")
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.15.1")
    testImplementation("androidx.test:core:1.6.1")
    testImplementation("androidx.test.ext:junit:1.2.1")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
    testImplementation("org.json:json:20240303")

    // Compose UI tests under Robolectric (no emulator): render and drive the
    // chat thread list to regression-test the scroll behavior.
    testImplementation(platform("androidx.compose:compose-bom:2024.12.01"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
