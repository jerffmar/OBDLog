import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.autometrics.ferrumobd"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.autometrics.ferrumobd"
        minSdk = 26
        targetSdk = 36
        versionCode = 10
        versionName = "0.9.1"

        val gitSha = providers.exec {
            commandLine("git", "rev-parse", "--short", "HEAD")
            workingDir = rootProject.projectDir.parentFile
        }.standardOutput.asText.map { it.trim() }.orElse("dev").get().ifBlank { "dev" }
        buildConfigField("String", "GIT_SHA", "\"$gitSha\"")

        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        aidl = false
        buildConfig = true
        shaders = false
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    val composeBom = platform(libs.androidx.compose.bom)
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    debugImplementation(libs.androidx.compose.ui.tooling)

    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.4")
    implementation("com.wireguard.android:tunnel:1.0.20230706")

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)

    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.espresso.core)
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}

val workspaceRootDir = rootProject.projectDir.parentFile

val debugApkSrc = layout.buildDirectory.file("outputs/apk/debug/app-debug.apk")
val debugApkDest = workspaceRootDir.resolve("OBDLog-debug.apk")

val copyDebugApkToRoot = tasks.register("copyDebugApkToRoot") {
    doNotTrackState("Copies compiled debug APK into workspace root")
    val srcProvider = debugApkSrc
    val dest = debugApkDest
    doLast {
        val src = srcProvider.get().asFile
        if (src.exists()) {
            src.copyTo(dest, overwrite = true)
            logger.lifecycle("Copied debug APK -> ${dest.absolutePath} (${dest.length()} bytes)")
        }
    }
}

val releaseApkDir = layout.buildDirectory.dir("outputs/apk/release")
val releaseApkDest = workspaceRootDir.resolve("OBDLog-release.apk")

val copyReleaseApkToRoot = tasks.register("copyReleaseApkToRoot") {
    doNotTrackState("Copies compiled release APK into workspace root")
    val dirProvider = releaseApkDir
    val dest = releaseApkDest
    doLast {
        val apk = dirProvider.get().asFile.listFiles()?.firstOrNull { it.extension == "apk" }
        if (apk != null && apk.exists()) {
            apk.copyTo(dest, overwrite = true)
            logger.lifecycle("Copied release APK -> ${dest.absolutePath} (${dest.length()} bytes)")
        }
    }
}

tasks.matching { it.name == "assembleDebug" }.configureEach {
    finalizedBy(copyDebugApkToRoot)
}

tasks.matching { it.name == "assembleRelease" }.configureEach {
    finalizedBy(copyReleaseApkToRoot)
}
