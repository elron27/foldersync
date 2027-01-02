// Gemeinsame Versionen: Der Android-Teil benutzt damit denselben Kotlin-Compiler wie der Kern.
plugins {
    kotlin("jvm") version "2.5.0" apply false
    kotlin("plugin.compose") version "2.5.0" apply false
    id("com.android.application") version "9.5.3" apply false
}
