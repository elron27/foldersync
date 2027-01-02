plugins { id("com.android.application"); kotlin("plugin.compose") }

android {
    namespace = "de.fotoabgleich.app"
    compileSdk { version = release(37) }
    defaultConfig {
        applicationId = "de.fotoabgleich.app"
        minSdk = 34
        targetSdk = 37
        // Mit -PappVersion=999 entsteht für den Update-Test eine scheinbar neuere App.
        versionCode = (findProperty("appVersion") as String?)?.toInt() ?: 4
        versionName = "1.3"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    // Der Schlüssel liegt außerhalb des Repos. Ohne ihn entsteht eine unsignierte APK.
    val schluessel = System.getenv("APP_KEYSTORE")
    if (schluessel != null) signingConfigs.create("fest") {
        storeFile = file(schluessel)
        storePassword = System.getenv("APP_KEYSTORE_PASSWORT")
        keyAlias = "fotoabgleich"
        keyPassword = System.getenv("APP_KEYSTORE_PASSWORT")
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            if (schluessel != null) signingConfig = signingConfigs.getByName("fest")
        }
    }
    buildFeatures { compose = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    packaging { resources.excludes += listOf("META-INF/versions/**", "META-INF/*.MF", "META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/DEPENDENCIES") }
    testOptions { unitTests.isIncludeAndroidResources = true; unitTests.all { it.environment("LC_ALL", "C.UTF-8"); it.maxHeapSize = "2g"; it.testLogging { events("failed", "skipped"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL } } }
    lint { abortOnError = true; checkReleaseBuilds = false }
}

// Die gemeinsamen Testhilfen des Kerns bringen JUnit 5 mit, Robolectric braucht JUnit 4.
configurations.configureEach { if (name.contains("UnitTest")) { exclude(module = "kotlin-test-junit5"); exclude(group = "org.junit.jupiter") } }

dependencies {
    implementation(project(":kern"))
    implementation(project(":smb"))
    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.13.1")
    testImplementation(testFixtures(project(":kern")))
    testImplementation(kotlin("test-junit", "2.5.0"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("androidx.test:core:1.7.0")
    testImplementation(platform("androidx.compose:compose-bom:2026.09.00"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
