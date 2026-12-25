plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "io.github.itzaeksia.daedalus"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.itzaeksia.daedalus"
        minSdk = 26
        targetSdk = 36
        versionCode = 2
        versionName = "0.0.2"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Set by the build workflow. Without them the release is left unsigned.
    val keystore = System.getenv("DAEDALUS_KEYSTORE")
    signingConfigs {
        if (keystore != null) create("release") {
            storeFile = file(keystore)
            storePassword = System.getenv("KEYSTORE_PASSWORD")
            keyAlias = System.getenv("KEY_ALIAS")
            keyPassword = System.getenv("KEY_PASSWORD")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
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
    testOptions {
        // The editor is plain Kotlin, so its tests need no phone. PdfBox only asks Android to write log lines.
        unitTests.isReturnDefaultValues = true
        unitTests.all { test ->
            // Only set when checking the editor against a folder of real PDFs.
            System.getProperty("daedalus.jobs")?.let {
                test.systemProperty("daedalus.jobs", it)
                test.outputs.upToDateWhen { false }
                test.outputs.cacheIf { false }
            }
            test.maxHeapSize = "2g"
        }
    }
    lint { abortOnError = false }
    // Keeps Google's encrypted dependency list out of the APK, as F-Droid asks.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

// PdfBox keeps its letter tables where only a phone can read them, so unpack them for the tests.
val pdfboxTables = configurations.create("pdfboxTables") { isTransitive = false }
val unpackTables = tasks.register<Sync>("unpackTables") {
    from({ pdfboxTables.map(::zipTree) }) { include("assets/**") }
    into(layout.buildDirectory.dir("pdfbox-tables"))
}

android.sourceSets["test"].resources.srcDir(layout.buildDirectory.dir("pdfbox-tables/assets"))
// PDFs made for testing, used both here and on the emulator.
android.sourceSets["test"].resources.srcDir("src/samples")
android.sourceSets["androidTest"].assets.srcDir("src/samples")
tasks.matching { it.name.startsWith("process") && it.name.endsWith("UnitTestJavaRes") }.configureEach { dependsOn(unpackTables) }

dependencies {
    pdfboxTables("com.tom-roush:pdfbox-android:2.0.27.0@aar")

    implementation(platform("androidx.compose:compose-bom:2025.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.9.4")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    // Opens and saves the file. The text editing itself is Daedalus's own.
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlin:kotlin-test:2.2.20")
    debugImplementation("androidx.compose.ui:ui-test-manifest")

    androidTestImplementation(platform("androidx.compose:compose-bom:2025.12.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
}
