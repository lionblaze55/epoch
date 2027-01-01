import java.io.File
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "app.epoch.budget"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.epoch.budget"
        minSdk = 26
        targetSdk = 35
        versionCode = 11
        versionName = "1.7.0"
        vectorDrawables { useSupportLibrary = true }
    }

    // Release signing, from either keystore.properties (storeFile, storePassword, keyAlias,
    // keyPassword; git-ignored) or the EPOCH_KEYSTORE / EPOCH_STORE_PASSWORD / EPOCH_KEY_ALIAS /
    // EPOCH_KEY_PASSWORD environment variables (what the release workflow uses). Without either,
    // release builds are signed with the local debug key so the optimised APK still installs.
    val keystoreProps = rootProject.file("keystore.properties").takeIf { it.exists() }?.let { f ->
        Properties().apply { f.inputStream().use { load(it) } }
    }
    fun signingValue(prop: String, env: String): String? = keystoreProps?.getProperty(prop) ?: System.getenv(env)
    val storePath = keystoreProps?.getProperty("storeFile")?.let { rootProject.file(it).path } ?: System.getenv("EPOCH_KEYSTORE")
    signingConfigs {
        if (storePath != null && File(storePath).exists()) {
            create("release") {
                storeFile = File(storePath)
                storePassword = signingValue("storePassword", "EPOCH_STORE_PASSWORD")
                keyAlias = signingValue("keyAlias", "EPOCH_KEY_ALIAS")
                keyPassword = signingValue("keyPassword", "EPOCH_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        debug {
            applicationIdSuffix = ".debug"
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
        compose = true
    }
    packaging {
        resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    }
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                it.systemProperty("epoch.out", rootProject.layout.buildDirectory.dir("test-out").get().asFile.absolutePath)
                // ParityTest reads the shared fixtures and golden files straight from web/test.
                it.systemProperty("epoch.web", rootProject.projectDir.resolve("../web").absolutePath)
                it.systemProperty("roborazzi.test.record", "true")
                it.maxHeapSize = "2g"
            }
        }
    }
    dependenciesInfo {
        // No Google-signed dependency metadata blob in the APK (F-Droid friendly).
        includeInApk = false
        includeInBundle = false
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.datastore:datastore-preferences:1.1.1")
    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    // Installs the bundled baseline profiles (Compose's + ours) so release builds start AOT-compiled.
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")

    // JVM tests: Robolectric runs the real framework (SAF, Compose rendering) without a device.
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.test:core-ktx:1.6.1")
    testImplementation("androidx.test.ext:junit-ktx:1.2.1")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.38.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.38.0")
}
