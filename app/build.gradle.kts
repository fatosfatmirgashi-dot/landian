import org.gradle.api.tasks.Exec
import java.io.File

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.kotlin.parcelize)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

val rustWorkspaceDir = rootProject.projectDir
val rustCoreDir = File(rustWorkspaceDir, "core")
val uniffiOutDir = layout.buildDirectory.dir("generated/source/uniffi/kotlin")
val jniLibsOutDir = layout.buildDirectory.dir("generated/jniLibs")

fun detectCargoBinDir(): String {
    val home = System.getProperty("user.home")
    val cargoBin = File(home, ".cargo/bin").absolutePath
    val existing = System.getenv("PATH").orEmpty()
    return if (existing.contains(cargoBin)) existing else "$cargoBin:$existing"
}

fun detectAndroidNdkHome(): String? {
    System.getenv("ANDROID_NDK_HOME")?.takeIf { File(it).isDirectory }?.let { return it }
    val sdkRoots = listOfNotNull(
        System.getenv("ANDROID_HOME"),
        System.getenv("ANDROID_SDK_ROOT"),
        "${System.getProperty("user.home")}/Library/Android/sdk",
        "/opt/homebrew/share/android-commandlinetools",
    )
    for (root in sdkRoots) {
        val ndkParent = File(root, "ndk")
        if (ndkParent.isDirectory) {
            val latest = ndkParent.listFiles()
                ?.filter { it.isDirectory && File(it, "toolchains").isDirectory }
                ?.maxByOrNull { it.name }
            if (latest != null) return latest.absolutePath
        }
    }
    return null
}

val hostLibName = when {
    System.getProperty("os.name").lowercase().contains("mac") -> "liblandian_core.dylib"
    System.getProperty("os.name").lowercase().contains("win") -> "landian_core.dll"
    else -> "liblandian_core.so"
}

val buildRustHostLib by tasks.registering(Exec::class) {
    description = "Builds landian-core host shared library for UniFFI bindgen and JVM unit tests"
    workingDir = rustWorkspaceDir
    environment("PATH", detectCargoBinDir())
    commandLine("cargo", "build", "--manifest-path", File(rustCoreDir, "Cargo.toml").absolutePath, "--lib")
    inputs.files(fileTree(File(rustCoreDir, "src")))
    inputs.file(File(rustCoreDir, "Cargo.toml"))
    inputs.file(File(rustWorkspaceDir, "Cargo.toml"))
    outputs.file(File(rustWorkspaceDir, "target/debug/$hostLibName"))
}

val generateUniFFIBindings by tasks.registering(Exec::class) {
    dependsOn(buildRustHostLib)
    description = "Generates Kotlin UniFFI bindings from landian-core"
    workingDir = rustWorkspaceDir
    environment("PATH", detectCargoBinDir())
    doFirst {
        uniffiOutDir.get().asFile.mkdirs()
    }
    commandLine(
        "cargo", "run",
        "--manifest-path", File(rustCoreDir, "Cargo.toml").absolutePath,
        "--features", "cli",
        "--bin", "uniffi-bindgen",
        "--",
        "generate",
        "--library", File(rustWorkspaceDir, "target/debug/$hostLibName").absolutePath,
        "--config", File(rustCoreDir, "uniffi.toml").absolutePath,
        "--language", "kotlin",
        "--no-format",
        "--out-dir", uniffiOutDir.get().asFile.absolutePath,
    )
    inputs.file(File(rustWorkspaceDir, "target/debug/$hostLibName"))
    inputs.file(File(rustCoreDir, "uniffi.toml"))
    outputs.dir(uniffiOutDir)
}

val buildRustAndroidLibs by tasks.registering(Exec::class) {
    description = "Cross-compiles landian-core for arm64-v8a, armeabi-v7a, x86_64 via cargo-ndk"
    workingDir = rustWorkspaceDir
    environment("PATH", detectCargoBinDir())
    detectAndroidNdkHome()?.let { environment("ANDROID_NDK_HOME", it) }
    doFirst {
        jniLibsOutDir.get().asFile.mkdirs()
    }
    commandLine(
        "cargo", "ndk",
        "-t", "arm64-v8a",
        "-t", "armeabi-v7a",
        "-t", "x86_64",
        "-o", jniLibsOutDir.get().asFile.absolutePath,
        "build", "--release",
        "--manifest-path", File(rustCoreDir, "Cargo.toml").absolutePath,
    )
    inputs.files(fileTree(File(rustCoreDir, "src")))
    inputs.file(File(rustCoreDir, "Cargo.toml"))
    inputs.file(File(rustWorkspaceDir, "Cargo.toml"))
    outputs.dir(jniLibsOutDir)
}

android {
    namespace = "eu.reluxgroup.landian"
    compileSdk = 36

    defaultConfig {
        applicationId = "eu.reluxgroup.landian"
        minSdk = 26
        targetSdk = 36
        versionCode = 103
        versionName = "1.1.2"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }
    }

    sourceSets {
        getByName("main") {
            java.srcDir(uniffiOutDir)
            jniLibs.srcDir(jniLibsOutDir)
        }
    }

    androidResources {
        localeFilters += listOf("de", "en", "sq")
    }

    buildTypes {
        debug {
            applicationIdSuffix = ""
            isDebuggable = true
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // Optional release signing via environment variables or gradle properties
            val keystorePath = System.getenv("LANDIAN_KEYSTORE_PATH")
                ?: project.findProperty("LANDIAN_KEYSTORE_PATH")?.toString()
            if (!keystorePath.isNullOrBlank() && file(keystorePath).exists()) {
                signingConfig = signingConfigs.create("release") {
                    storeFile = file(keystorePath)
                    storePassword = System.getenv("LANDIAN_KEYSTORE_PASSWORD")
                        ?: project.findProperty("LANDIAN_KEYSTORE_PASSWORD")?.toString()
                    keyAlias = System.getenv("LANDIAN_KEY_ALIAS")
                        ?: project.findProperty("LANDIAN_KEY_ALIAS")?.toString()
                    keyPassword = System.getenv("LANDIAN_KEY_PASSWORD")
                        ?: project.findProperty("LANDIAN_KEY_PASSWORD")?.toString()
                }
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        aidl = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            isReturnDefaultValues = true
            all {
                it.systemProperty(
                    "jna.library.path",
                    File(rustWorkspaceDir, "target/debug").absolutePath,
                )
            }
        }
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

tasks.named("preBuild") {
    dependsOn(generateUniFFIBindings, buildRustAndroidLibs)
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        freeCompilerArgs.addAll(
            "-Xannotation-default-target=param-property",
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3Api",
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3ExpressiveApi",
            "-opt-in=androidx.compose.animation.ExperimentalSharedTransitionApi",
            "-opt-in=androidx.compose.foundation.ExperimentalFoundationApi",
        )
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.profileinstaller)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.animation)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)

    // UniFFI JNA runtime (AAR for Android, JAR for JVM/Robolectric unit tests)
    implementation("${libs.jna.aar.get()}@aar")
    testImplementation(libs.jna.jvm)

    implementation(libs.androidx.work.runtime.ktx)

    implementation(libs.androidx.glance.appwidget)
    implementation(libs.androidx.glance.material3)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.hilt.work)
    ksp(libs.androidx.hilt.compiler)
    implementation(libs.androidx.hilt.navigation.compose)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.leakcanary.android)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)

    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.work.testing)
}
