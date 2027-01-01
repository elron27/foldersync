import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins { kotlin("jvm"); `java-library` }

dependencies {
    api(project(":kern"))
    implementation("com.hierynomus:smbj:0.15.0")
    testImplementation(testFixtures(project(":kern")))
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testRuntimeOnly("org.slf4j:slf4j-nop:2.0.17")
}
kotlin { compilerOptions { jvmTarget = JvmTarget.JVM_17 } }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
tasks.test {
    useJUnitPlatform()
    environment("LC_ALL", "C.UTF-8") // sonst scheitern Umlaute in Dateinamen
    // Die Tests laufen gegen echte Samba-Server, deren Zustand Gradle nicht kennt.
    outputs.upToDateWhen { false }
    maxParallelForks = 3
    testLogging { events("failed", "skipped"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}
