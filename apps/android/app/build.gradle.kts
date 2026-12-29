plugins {
    id("com.android.application") version "9.0.1"
    id("org.jetbrains.kotlin.plugin.compose") version "2.3.20"
}

val ndkRevision = "30.0.16248370"
val repo = rootDir.resolve("../..")
val rust = repo.resolve("crates/bindings-android")
val abis = listOf("arm64-v8a", "x86_64")

android {
    namespace = "dev.wasmdemo.lab"
    compileSdk = 36
    ndkVersion = ndkRevision
    defaultConfig {
        applicationId = "dev.wasmdemo.lab"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk { abiFilters += abis }
    }
    // cargo-ndk also copies the Web engine's cdylib. Its rlib is already linked into rust_android.
    packaging.jniLibs.excludes += "**/librust_engine.so"
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    sourceSets["androidTest"].assets.directories.add(repo.resolve("tests/media").path)
}

// Android Studio builds also work on a fresh checkout without Node.js.
val syncMotoTextures = tasks.register<Sync>("syncMotoTextures") {
    from(repo.resolve("assets/moto")) { include("*.webp") }
    into("src/main/assets")
    preserve { exclude("*.webp") }
}
tasks.named("preBuild") { dependsOn(syncMotoTextures) }

val sdk = androidComponents.sdkComponents.sdkDirectory
val cargo =
    providers
        .environmentVariable("CARGO")
        .orElse(
            File(System.getProperty("user.home"), ".cargo/bin/cargo").takeIf { it.exists() }?.path
                ?: "cargo"
        )

fun Exec.rustSources() {
    workingDir(rust)
    // Android Studio launched from a desktop launcher may not inherit ~/.cargo/bin.
    File(cargo.get()).parent?.let {
        environment("PATH", it + File.pathSeparator + System.getenv("PATH"))
    }
    inputs.files(repo.resolve("Cargo.toml"), repo.resolve("Cargo.lock"))
    for (dir in listOf(rust, repo.resolve("crates/core"), repo.resolve("crates/engine"))) {
        inputs.files(fileTree(dir) { include("src/**", "Cargo.*", "uniffi.toml") })
    }
}

listOf("debug", "release").forEach { variant ->
    val suffix = variant.replaceFirstChar { it.uppercase() }
    val output = layout.buildDirectory.dir("generated/jni/$variant")
    android.sourceSets[variant].jniLibs.directories.add(output.get().asFile.path)
    val native =
        tasks.register<Exec>("buildRust$suffix") {
            rustSources()
            inputs.property("ndk", ndkRevision)
            outputs.dir(output)
            environment("ANDROID_NDK_HOME", sdk.get().dir("ndk/$ndkRevision").asFile)
            commandLine(
                listOf(cargo.get(), "ndk", "--platform", "26", "-o", output.get().asFile.path) +
                    abis.flatMap { listOf("-t", it) } +
                    listOf("build", "--locked", "--lib", "--profile", "android-$variant")
            )
        }
    val generated = layout.buildDirectory.dir("generated/uniffi/$variant").get().asFile
    android.sourceSets[variant].kotlin.directories.add(generated.path)
    val bindings =
        tasks.register<Exec>("generate${suffix}Bindings") {
            rustSources()
            dependsOn(native)
            val library = output.get().file("arm64-v8a/librust_android.so").asFile
            inputs.file(library)
            outputs.dir(generated)
            commandLine(
                cargo.get(),
                "run",
                "--locked",
                "--features",
                "cli",
                "--bin",
                "bindgen",
                "--",
                "generate",
                "--library",
                library,
                "--language",
                "kotlin",
                "--no-format",
                "--out-dir",
                generated,
            )
        }
    tasks.matching { it.name == "pre${suffix}Build" }.configureEach { dependsOn(native, bindings) }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.03.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0")
    implementation("androidx.navigation:navigation-compose:2.9.7")
    implementation("androidx.media3:media3-transformer:1.9.2")
    implementation("androidx.media3:media3-effect:1.9.2")
    implementation("net.java.dev.jna:jna:5.18.1@aar")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
}
