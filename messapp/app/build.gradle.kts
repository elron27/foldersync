plugins { id("com.android.application") }

android {
    namespace = "de.fotoabgleich.mess.app"
    compileSdk { version = release(37) }
    defaultConfig {
        applicationId = "de.fotoabgleich.mess"
        minSdk = 34
        targetSdk = 37
        versionCode = 1
        versionName = "1"
    }
    // Der Schlüssel liegt außerhalb des Repos. Ohne ihn entsteht eine unsignierte APK.
    val schluessel = System.getenv("MESSAPP_KEYSTORE")
    if (schluessel != null) signingConfigs.create("fest") {
        storeFile = file(schluessel)
        storePassword = System.getenv("MESSAPP_KEYSTORE_PASSWORT")
        keyAlias = "messapp"
        keyPassword = System.getenv("MESSAPP_KEYSTORE_PASSWORT")
    }
    buildTypes {
        // Gemessen wird nur mit "release": Android führt Debug-Apps deutlich langsamer aus.
        release {
            isMinifyEnabled = false
            if (schluessel != null) signingConfig = signingConfigs.getByName("fest")
        }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    packaging { resources.excludes += listOf("META-INF/versions/**", "META-INF/*.MF", "META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/DEPENDENCIES") }
    testOptions { unitTests.isIncludeAndroidResources = true }
}

dependencies {
    implementation(project(":core"))
    testImplementation(kotlin("test-junit"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.18.1")
}
