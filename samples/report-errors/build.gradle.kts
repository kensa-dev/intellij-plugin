// Sample for trying the plugin's report-error highlighting: `./gradlew runIdeWithSample` from the plugin root.
// The tests pass, but failOnReportErrors fails the build on the statements Kensa cannot parse.
plugins {
    java
    kotlin("jvm") version "2.4.21"
}

repositories {
    mavenCentral()
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    testImplementation(platform("dev.kensa:kensa-bom:1.0.4"))
    testImplementation("dev.kensa:kensa-framework-junit6")
    testImplementation("dev.kensa:kensa-assertions-hamcrest")
    testImplementation(platform("org.junit:junit-bom:6.0.3"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
    // Report lands in build/kensa-output, where the plugin looks for it.
    systemProperty("kensa.output.root", layout.buildDirectory.get().asFile.absolutePath)
    systemProperty("kensa.fail.on.report.errors", "true")
}
