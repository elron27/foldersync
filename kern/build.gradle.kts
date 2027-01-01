import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins { kotlin("jvm"); `java-library`; `java-test-fixtures` }

dependencies {
    testFixturesApi(kotlin("test-junit5"))
    testFixturesApi("org.junit.jupiter:junit-jupiter:5.13.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}
kotlin { compilerOptions { jvmTarget = JvmTarget.JVM_17 } }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
tasks.test {
    useJUnitPlatform()
    environment("LC_ALL", "C.UTF-8") // sonst scheitern Umlaute in Dateinamen
    testLogging { events("failed", "skipped"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}
