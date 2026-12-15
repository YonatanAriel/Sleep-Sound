import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
}

// CircleCI pipeline number plus 100, so its builds install over the GitHub-built 1.0.24.
val run = System.getenv("VERSION_NUMBER")?.toIntOrNull()?.plus(100)
    ?: (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()

android {
    namespace = "com.yonatanariel.sleepsound"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.yonatanariel.sleepsound"
        minSdk = 26
        targetSdk = 35
        versionCode = run
        versionName = "1.0.$run"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Release signing key comes from GitHub Actions secrets (decoded to a file by the workflow).
    // Without it (local builds, or CI before the secrets exist) the build uses the machine's own
    // debug key, which can't update an installed release.
    val keystorePath: String? = System.getenv("SLEEP_KEYSTORE")
    val hasReleaseKey = keystorePath != null && file(keystorePath).exists()
    signingConfigs {
        if (hasReleaseKey) {
            create("release") {
                storeFile = file(keystorePath!!)
                storePassword = System.getenv("SLEEP_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("SLEEP_KEY_ALIAS") ?: "sleepsound"
                keyPassword = System.getenv("SLEEP_KEY_PASSWORD") ?: System.getenv("SLEEP_KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName(if (hasReleaseKey) "release" else "debug")
        }
    }

    // Device tests run against the same release APK that gets published.
    testBuildType = "release"

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    lint { abortOnError = false }
}

kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

dependencies {
    implementation(project(":core"))
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:rules:1.6.1")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.4.1")
}
