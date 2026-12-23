import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    // Renders Compose screens to PNG on the JVM (Robolectric), no phone or emulator needed.
    id("io.github.takahirom.roborazzi")
}

android {
    namespace = "de.jamdevlab.noduslux"
    compileSdk = 36

    defaultConfig {
        applicationId = "de.jamdevlab.noduslux"
        minSdk = 29
        targetSdk = 36
        versionCode = 2
        versionName = "0.2.0"
    }

    // Release signing: keystore.properties in the project root (local) or env vars (CI).
    // Neither the keystore nor the passwords are ever committed.
    val keystoreProps = Properties().apply {
        val f = rootProject.file("keystore.properties")
        if (f.exists()) f.inputStream().use { load(it) }
    }
    fun signingValue(prop: String, env: String): String? = keystoreProps.getProperty(prop) ?: System.getenv(env)
    val storePath = signingValue("storeFile", "SIGNING_KEYSTORE")
    signingConfigs {
        if (storePath != null) {
            create("release") {
                storeFile = file(storePath)
                storePassword = signingValue("storePassword", "SIGNING_STORE_PASSWORD")
                keyAlias = signingValue("keyAlias", "SIGNING_KEY_ALIAS")
                keyPassword = signingValue("keyPassword", "SIGNING_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // Without a release keystore (local test builds) fall back to the debug key.
            // The release workflow refuses to run without the real key.
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
        // Test builds: as fast as release (minified), but installable next to it.
        create("dev") {
            initWith(getByName("release"))
            applicationIdSuffix = ".dev"
            versionNameSuffix = "-dev"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all { test ->
                // One test JVM with a fixed heap, so Robolectric can't eat all memory on small machines.
                test.maxHeapSize = "1g"
                test.maxParallelForks = 1
                // Screenshot tests are slow; they only run with -Pscreenshots (see CLAUDE.md).
                if (!project.hasProperty("screenshots")) test.exclude("**/screenshots/**")
            }
        }
    }

    // Android 13+ offers a per-app language choice (English / German) in system settings.
    androidResources {
        generateLocaleConfig = true
    }
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.09.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.9.4")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")

    testImplementation("junit:junit:4.13.2")
    // Screenshot tests (design review and docs only)
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("androidx.test.ext:junit:1.3.0")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.81.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.81.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
