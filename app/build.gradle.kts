import org.gradle.api.tasks.testing.Test
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
}

val localKeystoreProps =
    Properties().apply {
        val propsFile = rootProject.file("keystore.properties")
        if (propsFile.isFile) propsFile.inputStream().use(::load)
    }

val releaseSigningEnvironment =
    mapOf(
        "ANDROID_KEYSTORE_FILE" to
            (providers.environmentVariable("ANDROID_KEYSTORE_FILE").orNull ?: localKeystoreProps.getProperty("storeFile")),
        "ANDROID_KEYSTORE_PASSWORD" to
            (providers.environmentVariable("ANDROID_KEYSTORE_PASSWORD").orNull ?: localKeystoreProps.getProperty("storePassword")),
        "ANDROID_KEY_ALIAS" to (providers.environmentVariable("ANDROID_KEY_ALIAS").orNull ?: localKeystoreProps.getProperty("keyAlias")),
        "ANDROID_KEY_PASSWORD" to
            (providers.environmentVariable("ANDROID_KEY_PASSWORD").orNull ?: localKeystoreProps.getProperty("keyPassword")),
    )
val configuredSigningValues = releaseSigningEnvironment.filterValues { !it.isNullOrBlank() }

require(configuredSigningValues.isEmpty() || configuredSigningValues.size == releaseSigningEnvironment.size) {
    "Release signing is partially configured; provide every ANDROID_KEYSTORE_* and ANDROID_KEY_* value."
}

// R8 minification is enabled by default for release builds (pass -Ptzanhan.minifyRelease=false to disable).
val minifyRelease = (providers.gradleProperty("tzanhan.minifyRelease").orNull ?: "true").toBoolean()

android {
    namespace = "io.github.colonelpanic8.freefall"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "io.github.hermon586.tzanhan"
        minSdk = 24
        targetSdk = 37
        versionCode = providers.environmentVariable("TZANHAN_VERSION_CODE").orNull?.toInt() ?: 1
        versionName = providers.environmentVariable("TZANHAN_VERSION_NAME").orNull ?: "1.0.0"
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    if (configuredSigningValues.isNotEmpty()) {
        signingConfigs.create("release") {
            storeFile = file(checkNotNull(releaseSigningEnvironment["ANDROID_KEYSTORE_FILE"]))
            storePassword = releaseSigningEnvironment["ANDROID_KEYSTORE_PASSWORD"]
            keyAlias = releaseSigningEnvironment["ANDROID_KEY_ALIAS"]
            keyPassword = releaseSigningEnvironment["ANDROID_KEY_PASSWORD"]
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = minifyRelease
            isShrinkResources = minifyRelease
            vcsInfo {
                include = false
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            if (configuredSigningValues.isNotEmpty()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    androidResources {
        localeFilters += listOf("en", "he", "iw")
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    buildFeatures {
        aidl = true
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        abortOnError = true
        checkDependencies = false
        checkReleaseBuilds = false
        warningsAsErrors = true
        // Prevent external Maven releases from breaking reproducible CI builds,
        // and allow ARM-only release ABI filters (excluding ~29 MB of x86/x86_64 WebRTC libs).
        disable += setOf("AndroidGradlePluginVersion", "ChromeOsAbiSupport", "GradleDependency", "NewerVersionAvailable")
    }

    packaging {
        resources.excludes +=
            setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "/META-INF/**/LICENSE.txt",
                "/META-INF/DEPENDENCIES",
                "/META-INF/*.version",
                "/about.html",
                "/DebugProbesKt.bin",
                "/kotlin/*.kotlin_builtins",
                "/kotlin/**/*.kotlin_builtins",
            )
    }
}

androidComponents {
    beforeVariants { variantBuilder ->
        variantBuilder.androidTest.enable = false
    }
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
    }
}

tasks.withType<Test>().configureEach {
    maxHeapSize = "512m"
    jvmArgs("-XX:TieredStopAtLevel=1")
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)
    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)
    implementation(libs.webrtc)

    debugImplementation(libs.androidx.compose.ui.tooling)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
