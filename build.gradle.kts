import com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar
import org.gradle.api.tasks.testing.logging.TestExceptionFormat

plugins {
    java
    application
    alias(libs.plugins.shadow)
}

java {
    withSourcesJar()
}

// vib-MC ships as a rolling release, so the jar no longer carries a fixed version
// number. CI passes -PbuildVersion (see .github/workflows/release.yml); local builds
// fall back to "dev".
val buildVersion = providers.gradleProperty("buildVersion").getOrElse("dev")

tasks.withType<JavaCompile>().configureEach {
    options.release.set(8)
    options.encoding = "UTF-8"
    options.compilerArgs.addAll(listOf("-Xlint:all", "-Xlint:-processing"))
}

application {
    mainClass.set("net.vibmc.server.VibMC")
}

repositories {
    mavenCentral()
    maven { url = uri("https://repo.codemc.io/repository/maven-releases/") }
}

dependencies {
    implementation(libs.netty.all)
    implementation(libs.packetevents.api)
    implementation(libs.packetevents.netty.common)
    implementation(libs.adventure.api)
    implementation(libs.adventure.nbt)
    implementation(libs.adventure.text.serializer.gson)
    implementation(libs.adventure.text.serializer.legacy)
    implementation(libs.adventure.text.serializer.gson.legacy.impl)
    implementation(libs.gson)

    testImplementation(libs.junit.jupiter)
    testImplementation(libs.junit.platform.launcher)
}

// ViaVersion mappings NBT data used as the registry/mapping source.
// The raw repository contains many files, but we only bundle the compiled NBT/JSON assets.
val viaMappingsRoot = file("src/main/resources/vendored/viaversion-mappings")
sourceSets {
    main {
        resources.exclude("vendored/viaversion-mappings/**")
    }
}
tasks.named<ProcessResources>("processResources") {
    from(viaMappingsRoot) {
        into("vendored/viaversion-mappings")
        include("*.nbt")
        include("*.json")
    }
}

tasks.register("verifyViaMappingsResources") {
    dependsOn(tasks.named("processResources"))
    doLast {
        val root = layout.buildDirectory.dir("resources/main/vendored/viaversion-mappings").get().asFile
        val bundled = fileTree(root).files
        val paths = bundled.map { file ->
            root.toPath().relativize(file.toPath()).toString().replace('\\', '/')
        }.toSet()
        val required = setOf(
            "block-connections.json",
            "dimension-registry-1.16.2.nbt",
            "mappings-26.2to26.3.nbt",
            "block-transformer-registry-26.3.nbt"
        )
        val missing = required - paths
        if (missing.isNotEmpty()) {
            throw GradleException("Missing required ViaVersion mapping assets: ${missing.sorted().joinToString(", ")}")
        }
        if (bundled.size < 50) {
            throw GradleException("ViaVersion mapping bundle is incomplete: only ${bundled.size} files")
        }
        paths.forEach { path ->
            val allowed = path.endsWith(".nbt") || path.endsWith(".json")
            if (!allowed) throw GradleException("Unexpected bundled viaversion-mappings resource: $path")
        }
    }
}

tasks.named<Test>("test") {
    useJUnitPlatform()
    testLogging {
        events("passed", "skipped", "failed")
        exceptionFormat = TestExceptionFormat.FULL
    }
}

tasks.named<Jar>("jar") {
    manifest {
        attributes(
            "Main-Class" to "net.vibmc.server.VibMC",
            "Implementation-Title" to "vib-MC",
            "Implementation-Version" to buildVersion
        )
    }
    archiveBaseName.set("vib-mc")
    archiveVersion.set("")
    archiveClassifier.set("plain")
}

tasks.named<ShadowJar>("shadowJar") {
    archiveBaseName.set("vib-mc")
    archiveVersion.set("")
    archiveClassifier.set("")
    // Shadow 9 excludes duplicate resources before transformers by default. Service providers
    // must reach ServiceFileTransformer so PacketEvents and Adventure providers are all merged.
    duplicatesStrategy = DuplicatesStrategy.INCLUDE
    mergeServiceFiles()
    append("META-INF/io.netty.versions.properties")
    exclude("META-INF/maven/**")
}

tasks.named("build") { dependsOn(tasks.named("shadowJar")) }
tasks.named("check") { dependsOn(tasks.named("verifyViaMappingsResources")) }
tasks.named("startScripts") { dependsOn(tasks.named("shadowJar")) }
