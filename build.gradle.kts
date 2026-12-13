plugins {
    // this is necessary to avoid the plugins to be loaded multiple times
    // in each subproject's classloader
    alias(libs.plugins.androidApplication) apply false
    alias(libs.plugins.androidMultiplatformLibrary) apply false
    alias(libs.plugins.composeMultiplatform) apply false
    alias(libs.plugins.composeCompiler) apply false
    alias(libs.plugins.kotlinJvm) apply false
    alias(libs.plugins.kotlinMultiplatform) apply false
    alias(libs.plugins.ktor) apply false
    alias(libs.plugins.kotlin.serialization) apply false
}

val synapticCoreDir = providers.gradleProperty("synapse.coreDir")
    .orElse(providers.environmentVariable("SYNAPTIC_CORE_DIR"))
    .map { file(it) }
    .orElse(layout.projectDirectory.dir("../Synaptic Core").asFile)

tasks.register<Exec>("buildSynapseCore") {
    group = "native"
    description = "Builds the standalone Synaptic Core engine and stages the desktop executable"
    val engineDir = synapticCoreDir.get()
    val targetDir = layout.buildDirectory.dir("synapticCore").get().asFile
    val exeName = if (System.getProperty("os.name").startsWith("Windows", ignoreCase = true)) {
        "synapse-core.exe"
    } else {
        "synapse-core"
    }
    workingDir = engineDir
    commandLine("cargo", "build", "--locked", "--release", "--bin", "synapse-core", "--target-dir", targetDir)
    doFirst {
        require(engineDir.resolve("Cargo.toml").isFile) {
            "Synaptic Core was not found at $engineDir. Set -Psynapse.coreDir or SYNAPTIC_CORE_DIR."
        }
    }
    doLast {
        val built = targetDir.resolve("release/$exeName")
        copy {
            from(built)
            into(file("bin"))
        }
    }
}

// Store each target's lock only after its own workspace has been installed.
tasks.matching { it.name == "kotlinStoreYarnLock" }.configureEach {
    dependsOn("kotlinNpmInstall")
}
tasks.matching { it.name == "kotlinWasmStoreYarnLock" }.configureEach {
    dependsOn("kotlinWasmNpmInstall")
}

// Both Yarn processes use the same network mutex and package cache on Windows.
tasks.matching { it.name == "kotlinWasmNpmInstall" }.configureEach {
    mustRunAfter("kotlinNpmInstall")
}
