import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

dependencies {
    implementation(projects.app.shared)

    implementation(compose.desktop.currentOs)
    implementation(compose.components.resources)
    implementation(libs.kotlinx.coroutinesSwing)

    implementation(libs.compose.uiToolingPreview)
    implementation(libs.compose.material3)
    implementation(libs.koin.compose)

    implementation("net.java.dev.jna:jna:5.14.0")
    implementation("net.java.dev.jna:jna-platform:5.14.0")
}

val windowsEngineResources = layout.buildDirectory.dir("windowsEngineResources")
val stageWindowsEngine = if (System.getProperty("os.name").startsWith("Windows", ignoreCase = true)) {
    val suppliedEngine = providers.gradleProperty("synapse.windowsEngine").orNull?.let { file(it) }
    val engine = suppliedEngine ?: rootProject.file("bin/synapse-core.exe")
    tasks.register<Sync>("stageWindowsEngine") {
        if (suppliedEngine == null && !engine.isFile) {
            dependsOn(":buildSynapseCore")
        }
        from(provider {
            require(engine.isFile) { "Synapse Core executable is missing at $engine" }
            engine
        }) {
            into("windows-x64")
            rename { "synapse-core.exe" }
        }
        into(windowsEngineResources)
    }
} else {
    null
}

compose.desktop {
    application {
        mainClass = "com.arcadelabs.synapse.MainKt"

        jvmArgs += listOf(
            "-XX:+UseG1GC",
            "-XX:+UseStringDeduplication"
        )

        buildTypes.release.proguard {
            isEnabled.set(false)
            configurationFiles.from(project.file("proguard-rules.pro"))
        }

        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb, TargetFormat.Exe)
            if (stageWindowsEngine != null) {
                appResourcesRootDir.set(windowsEngineResources)
            }
            packageName = "Synapse"
            packageVersion = "1.0.32"
            description = "Synapse - Continuous Peer-to-Peer File Synchronization"
            vendor = "ArcadeLabs"
            windows {
                dirChooser = true
                shortcut = true
                menu = true
                menuGroup = "Synapse"
                iconFile.set(project.file("icon.ico"))
            }
        }
    }
}

if (stageWindowsEngine != null) {
    tasks.matching { it.name == "prepareAppResources" }.configureEach {
        dependsOn(stageWindowsEngine)
    }
    // Compose can reuse a distribution when only the bundled daemon changes.
    tasks.matching { it.name == "createDistributable" || it.name == "createReleaseDistributable" }.configureEach {
        inputs.files(stageWindowsEngine).withPropertyName("windowsEngine")
    }
}
