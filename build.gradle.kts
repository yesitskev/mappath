import com.vanniktech.maven.publish.JavadocJar
import com.vanniktech.maven.publish.KotlinJvm

plugins {
    kotlin("jvm") version "2.4.21"
    id("org.jetbrains.dokka") version "2.3.1"
    id("com.vanniktech.maven.publish") version "0.37.0"
}

group = "io.github.yesitskev"

repositories {
    mavenCentral()
}

dependencies {
    testImplementation(kotlin("test"))
}

// The Kotlin Gradle plugin pins Bouncy Castle 1.84, which has known vulnerabilities fixed in 1.85.
// This only affects build tooling and can be removed once Kotlin ships a patched version.
configurations.named { it == "kotlinBouncyCastleConfiguration" }.configureEach {
    resolutionStrategy.eachDependency {
        if (requested.group == "org.bouncycastle") {
            useVersion("1.87")
        }
    }
}

kotlin {
    jvmToolchain(17)
    compilerOptions {
        apiVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_2_0)
        languageVersion.set(org.jetbrains.kotlin.gradle.dsl.KotlinVersion.KOTLIN_2_0)
    }
}

tasks.test {
    useJUnitPlatform()
}

dokka {
    dokkaPublications.html {
        outputDirectory.set(layout.projectDirectory.dir("docs"))
    }
}

mavenPublishing {
    publishToMavenCentral(automaticRelease = true)
    signAllPublications()

    configure(KotlinJvm(javadocJar = JavadocJar.Dokka("dokkaGeneratePublicationHtml"), sourcesJar = true))

    coordinates(
        groupId = project.group.toString(),
        artifactId = "mappath",
        version = project.version.toString(),
    )

    pom {
        name.set("mappath")
        description.set("A lightweight Kotlin library for evaluating JSONPath-like expressions over Map structures.")
    }
}