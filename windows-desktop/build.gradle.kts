plugins {
    kotlin("jvm") version "2.1.20"
    application
}

group = "com.aistudio.cleansearch"
version = "2.0.0"

repositories {
    mavenCentral()
}

kotlin {
    jvmToolchain(17)
}

// Directly reuse CleanSearch's 100% pure-Kotlin search, TREC-7 ranking, extraction, and network sources
sourceSets {
    main {
        kotlin {
            srcDirs(
                "src/main/kotlin",
                "../app/src/main/java/com/example/search/engine",
                "../app/src/main/java/com/example/search/extraction",
                "../app/src/main/java/com/example/search/data/network"
            )
        }
    }
}

dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.json:json:20240303")
}

application {
    mainClass.set("com.example.desktop.CleanSearchDesktopAppKt")
}

val desktopUberJar by tasks.registering(Jar::class) {
    group = "distribution"
    description = "Builds a runnable fat JAR containing CleanSearch Desktop and all dependencies."
    archiveBaseName.set("CleanSearch-desktop")
    archiveClassifier.set("all")
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    manifest {
        attributes["Main-Class"] = "com.example.desktop.CleanSearchDesktopAppKt"
    }
    from(sourceSets.main.get().output)
    dependsOn(configurations.runtimeClasspath)
    from({
        configurations.runtimeClasspath.get()
            .filter { it.name.endsWith(".jar") }
            .map { zipTree(it) }
    })
}

val prepareJpackageInput by tasks.registering(Copy::class) {
    dependsOn(desktopUberJar)
    from(desktopUberJar.map { it.archiveFile })
    into(layout.buildDirectory.dir("jpackage-input"))
}

val packageWindowsExe by tasks.registering(Exec::class) {
    group = "distribution"
    description = "Packages a standalone Windows CleanSearch.exe (portable app-image) using JDK jpackage. Must be run on Windows."
    dependsOn(prepareJpackageInput)

    val inputDir = layout.buildDirectory.dir("jpackage-input").get().asFile
    val outputDir = layout.buildDirectory.dir("windows-dist").get().asFile
    val jarName = "CleanSearch-desktop-${project.version}-all.jar"

    doFirst {
        val os = System.getProperty("os.name").lowercase()
        if (!os.contains("win")) {
            throw GradleException(
                "jpackage Windows .exe creation must run on Windows (detected OS: $os). " +
                    "Run windows-desktop/build-windows-exe.ps1 on Windows or trigger the GitHub Actions workflow."
            )
        }
        outputDir.deleteRecursively()
        outputDir.mkdirs()
    }

    commandLine(
        "jpackage",
        "--type", "app-image",
        "--name", "CleanSearch",
        "--app-version", project.version.toString(),
        "--vendor", "CleanSearch",
        "--description", "CleanSearch TREC-7 Hybrid Search & Algorithmic Extraction",
        "--input", inputDir.absolutePath,
        "--main-jar", jarName,
        "--main-class", "com.example.desktop.CleanSearchDesktopAppKt",
        "--dest", outputDir.absolutePath
    )
}

val packageWindowsInstaller by tasks.registering(Exec::class) {
    group = "distribution"
    description = "Builds a Windows CleanSearch-2.0.0.exe installer (requires WiX Toolset 3.x on Windows)."
    dependsOn(prepareJpackageInput)

    val inputDir = layout.buildDirectory.dir("jpackage-input").get().asFile
    val outputDir = layout.buildDirectory.dir("windows-installer").get().asFile
    val jarName = "CleanSearch-desktop-${project.version}-all.jar"

    doFirst {
        val os = System.getProperty("os.name").lowercase()
        if (!os.contains("win")) {
            throw GradleException("Windows installer packaging must be executed on Windows.")
        }
        outputDir.deleteRecursively()
        outputDir.mkdirs()
    }

    commandLine(
        "jpackage",
        "--type", "exe",
        "--name", "CleanSearch",
        "--app-version", project.version.toString(),
        "--vendor", "CleanSearch",
        "--description", "CleanSearch TREC-7 Hybrid Search & Algorithmic Extraction",
        "--win-dir-chooser",
        "--win-menu",
        "--win-shortcut",
        "--input", inputDir.absolutePath,
        "--main-jar", jarName,
        "--main-class", "com.example.desktop.CleanSearchDesktopAppKt",
        "--dest", outputDir.absolutePath
    )
}
