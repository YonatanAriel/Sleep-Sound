// Loads both plugins once for the whole build, so the app module (Kotlin built into the
// Android plugin) compiles with the same Kotlin version as :core instead of the older one
// the Android plugin brings by default.
plugins {
    id("com.android.application") apply false
    id("org.jetbrains.kotlin.jvm") apply false
}
