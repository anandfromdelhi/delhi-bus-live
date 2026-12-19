import java.io.FileInputStream
import java.util.Properties

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.compose.compiler)
  alias(libs.plugins.kotlin.serialization)
  alias(libs.plugins.google.services)
}

val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
  if (keystorePropertiesFile.exists()) {
    FileInputStream(keystorePropertiesFile).use { load(it) }
  }
}

android {
  namespace = "com.cityzip.live"
  compileSdk = 36
  defaultConfig {
    applicationId = "com.cityzip.live"
    minSdk = 26
    targetSdk = 36
    versionCode = 10
    versionName = "1.3.5"
    val splitAbi = providers.gradleProperty("splitAbi").map { it.toBoolean() }.getOrElse(false)
    if (!splitAbi) {
      ndk {
        abiFilters += listOf("arm64-v8a", "armeabi-v7a")
      }
    }
  }

  val splitAbi = providers.gradleProperty("splitAbi").map { it.toBoolean() }.getOrElse(false)
  if (splitAbi) {
    splits {
      abi {
        isEnable = true
        reset()
        include("arm64-v8a", "armeabi-v7a")
        isUniversalApk = false
      }
    }
  }

  bundle {
    abi { enableSplit = true }
    density { enableSplit = true }
    language { enableSplit = false }
  }

  signingConfigs {
    if (keystorePropertiesFile.exists()) {
      create("release") {
        storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
        storePassword = keystoreProperties.getProperty("storePassword")
        keyAlias = keystoreProperties.getProperty("keyAlias")
        keyPassword = keystoreProperties.getProperty("keyPassword")
      }
    }
  }

  buildTypes {
    release {
      // R8 shrinking & obfuscation are enabled by default for release; pass -PreleaseMinify=false to disable.
      val enableReleaseMinify = providers.gradleProperty("releaseMinify").map { it.toBoolean() }.getOrElse(true)
      isMinifyEnabled = enableReleaseMinify
      isShrinkResources = enableReleaseMinify
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      if (keystorePropertiesFile.exists()) {
        signingConfig = signingConfigs.getByName("release")
      }
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
  }
  buildFeatures {
    compose = true
    aidl = false
    buildConfig = false
    shaders = false
  }

  packaging {
    resources {
      excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
  }

  androidResources {
    noCompress += listOf("onnx")
    localeFilters += listOf("en", "hi")
  }
}

kotlin {
  jvmToolchain(21)
}

dependencies {
  val composeBom = platform(libs.androidx.compose.bom)
  implementation(composeBom)
  androidTestImplementation(composeBom)

  // Core Android dependencies
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.activity.compose)

  // Arch Components
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.viewmodel.compose)

  // Compose
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.kotlinx.serialization.json)
  implementation(libs.okhttp)
  implementation(libs.play.services.location)
  // Tooling
  debugImplementation(libs.androidx.compose.ui.tooling)
  // Instrumented tests
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  debugImplementation(libs.androidx.compose.ui.test.manifest)

  // Local tests: jUnit, coroutines, Android runner
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)

  // Instrumented tests: jUnit rules and runners
  androidTestImplementation(libs.androidx.test.core)
  androidTestImplementation(libs.androidx.test.ext.junit)
  androidTestImplementation(libs.androidx.test.runner)
  androidTestImplementation(libs.androidx.test.espresso.core)

  // Navigation
  implementation(libs.androidx.navigation3.ui)
  implementation(libs.androidx.navigation3.runtime)
  implementation(libs.androidx.lifecycle.viewmodel.navigation3)

  // Background sync
  implementation(libs.androidx.work.runtime.ktx)

  // MapLibre (free vector/OSM tiles)
  implementation(libs.maplibre.android)

  // CameraX + Bundled Offline ML Kit OCR (Latin + Devanagari)
  implementation(libs.androidx.camera.core)
  implementation(libs.androidx.camera.camera2)
  implementation(libs.androidx.camera.lifecycle)
  implementation(libs.androidx.camera.view)
  implementation(libs.mlkit.text.recognition)
  implementation(libs.mlkit.text.recognition.devanagari)

  // Bundled Offline Bilingual (EN + HI) ASR via Sherpa-ONNX
  implementation(files("libs/sherpa-onnx-2.0.4.aar"))

  // Play Store In-App Updates (Flexible/Immediate)
  implementation(libs.play.app.update.ktx)

  // Async image & animated GIF banners
  implementation(libs.coil.compose)
  implementation(libs.coil.gif)
  implementation(libs.coil.network.okhttp)

  // Firebase Cloud Messaging (push transport only)
  implementation(platform(libs.firebase.bom))
  implementation(libs.firebase.messaging)
}
