pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
    plugins {
        id("com.android.application") version "9.5.3"
        id("org.jetbrains.kotlin.android") version "2.5.0"
        id("org.jetbrains.kotlin.jvm") version "2.5.0"
    }
}
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "SleepSound"
include(":core")
// The Android module needs the Android SDK; skip it with -PcoreOnly=true.
if (providers.gradleProperty("coreOnly").orNull != "true") include(":app")
