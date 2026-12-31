import com.palantir.gradle.gitversion.VersionDetails
import org.gradle.api.file.DuplicatesStrategy
import org.gradle.api.tasks.bundling.AbstractArchiveTask
import org.gradle.api.tasks.bundling.Zip
import org.gradle.api.tasks.scala.ScalaCompile
import org.gradle.api.tasks.testing.AbstractTestTask

// *****************************************************************************
// Build settings
// *****************************************************************************

plugins {
    scala
    application
    id("com.gradleup.shadow") version "9.6.1"
    id("com.diffplug.spotless") version "8.12.0"
    id("com.palantir.git-version") version "5.2.0"
}

group = "com.owlandrews"

// Replacement for sbt-dynver: `<tag>` on a clean tag, `<tag>_<distance>_<hash>` ahead of one,
// `<baseVersion>_<hash>` when there are no tags and `<baseVersion>_nogit` outside a git checkout.
// `_` is the separator because the default `+` is not compatible with docker tags.
val baseVersion = "0.0.5"

val git = runCatching {
    (extra["versionDetails"] as groovy.lang.Closure<*>).call() as VersionDetails
}.getOrNull()

val gitVersion = if (git == null) {
    "${baseVersion}_nogit"
} else {
    val lastTag: String? = git.lastTag
    when {
        lastTag == null -> "${baseVersion}_${git.gitHash}"
        git.isCleanTag -> lastTag.removePrefix("v")
        else -> "${lastTag.removePrefix("v")}_${git.commitDistance}_${git.gitHash}"
    }
}

version = gitVersion.replace("+", "_")

repositories {
    mavenCentral()
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

scala {
    scalaVersion = "2.13.18"
}

dependencies {
    implementation("org.typelevel:cats-core_2.13:2.13.0")
    implementation("org.typelevel:cats-effect_2.13:3.7.2")
    implementation("com.monovore:decline_2.13:2.6.2")
    implementation("com.monovore:decline-effect_2.13:2.6.2")
    implementation("com.twelvemonkeys.imageio:imageio-tga:3.15.3")
    implementation("ch.qos.logback:logback-classic:1.6.10")
    implementation("com.typesafe.scala-logging:scala-logging_2.13:3.9.6")

    testImplementation("org.scalameta:munit_2.13:0.7.29")
    testImplementation("org.scalameta:munit-scalacheck_2.13:0.7.29")
}

application {
    mainClass = "com.owlandrews.satiator.rings.cli.App"
}

// *****************************************************************************
// Project settings
// *****************************************************************************

tasks.withType<ScalaCompile>().configureEach {
    scalaCompileOptions.additionalParameters = listOf(
        "-unchecked",
        "-deprecation",
        "-language:_",
        "-encoding",
        "UTF-8",
        "-Xlint",
        // Keep the Java 8 bytecode level the sbt build produced instead of letting Gradle
        // derive it from the JDK 21 toolchain.
        "-release:8",
    )
}

// The project has no tests yet; Gradle 9 otherwise fails when a test task discovers none.
tasks.withType<AbstractTestTask>().configureEach {
    failOnNoDiscoveredTests = false
}

spotless {
    scala {
        scalafmt("2.7.5").configFile(".scalafmt.conf").scalaMajorVersion("2.13")
    }
}

// sbt-assembly equivalent: single runnable jar, merging service providers (imageio/spi,
// slf4j) and discarding module descriptors.
tasks.shadowJar {
    archiveFileName = "satiator-rings-cli-assembly.jar"
    exclude("module-info.class", "META-INF/versions/*/module-info.class")
    duplicatesStrategy = DuplicatesStrategy.INCLUDE
    mergeServiceFiles()
    filesNotMatching("META-INF/services/**") {
        duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    }
}

// *****************************************************************************
// Reproducible release bundle
// *****************************************************************************

// Constant entry timestamps and a stable entry order, so rebuilding the same commit
// produces byte-identical jars on any machine.
tasks.withType<AbstractArchiveTask>().configureEach {
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
}

// The release zip the README documents: the `satiator-rings` launcher next to the
// assembly jar, plus the license. Permissions are pinned instead of inherited from the
// build machine, which together with the ordering/timestamps above makes it reproducible.
val releaseZip by tasks.registering(Zip::class) {
    group = "distribution"
    description = "Builds the reproducible satiator-rings-cli.zip release bundle."
    dependsOn(tasks.shadowJar)

    archiveFileName = "satiator-rings-cli.zip"
    destinationDirectory = layout.buildDirectory.dir("release")

    filePermissions { unix("0644") }
    dirPermissions { unix("0755") }

    from(tasks.shadowJar)
    from("satiator-rings") { filePermissions { unix("0755") } }
    from("LICENSE", "NOTICE", "README.md")
}
