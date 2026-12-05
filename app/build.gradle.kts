plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.compose.compiler)
  alias(libs.plugins.kotlin.serialization)
  alias(libs.plugins.ksp)
}

fun resolveGitVersionCode(): Int {
  return try {
    val proc = ProcessBuilder("git", "rev-list", "--count", "HEAD")
      .directory(rootProject.projectDir)
      .redirectErrorStream(true)
      .start()
    val count = proc.inputStream.bufferedReader().readText().trim().toIntOrNull()
    proc.waitFor()
    (count ?: 1).coerceAtLeast(1) + 10
  } catch (_: Exception) {
    20
  }
}

val computedVersionCode = resolveGitVersionCode()

android {
  namespace = "com.macbernardsoft.handled"
  compileSdk = 36
  defaultConfig {
    applicationId = "com.macbernardsoft.handled"
    minSdk = 26
    targetSdk = 35
    versionCode = computedVersionCode
    versionName = "1.0.$computedVersionCode"
    // Prompt F5 + H1: READ_SMS ingestion is gated to sideloaded builds only.
    // Google Play restricts READ_SMS to the default SMS handler, so Play release builds set this to false.
    buildConfigField("boolean", "ENABLE_SIDELOAD_SMS_INGESTION", "true")
    // Prompt R2: Direct ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS dialog is sideload-only;
    // Play builds deep-link to system battery optimization settings instead.
    buildConfigField("boolean", "ALLOW_DIRECT_BATTERY_EXEMPTION_PROMPT", "true")
    // Prompt E1: AppAuth OAuth redirect scheme for on-device Gmail sign-in
    manifestPlaceholders["appAuthRedirectScheme"] = "com.macbernardsoft.handled"
  }

  buildTypes {
    release {
      isMinifyEnabled = false
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      buildConfigField("boolean", "ENABLE_SIDELOAD_SMS_INGESTION", "false")
      buildConfigField("boolean", "ALLOW_DIRECT_BATTERY_EXEMPTION_PROMPT", "false")
    }
  }
  compileOptions {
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
      excludes += "/META-INF/NOTICE.md"
      excludes += "/META-INF/LICENSE.md"
    }
  }
}

kotlin {
  jvmToolchain(17)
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

  // Encrypted local storage: Room + KSP + SQLCipher
  implementation(libs.androidx.room.runtime)
  implementation(libs.androidx.room.ktx)
  ksp(libs.androidx.room.compiler)
  testImplementation(libs.androidx.room.testing)
  implementation(libs.androidx.sqlite.ktx)
  implementation(libs.sqlcipher.android)

  // Background work
  implementation(libs.androidx.work.runtime.ktx)
  androidTestImplementation(libs.androidx.work.testing)

  // Glance home-screen & lock-screen widgets (Prompt F2 & F3)
  implementation(libs.androidx.glance.appwidget)
  implementation(libs.androidx.glance.material3)

  // Bundled 100% on-device OCR for receipt capture (Prompt G3); INTERNET stripped in manifest
  implementation(libs.mlkit.text.recognition)

  // Prompt R1: On-device MediaPipe LLM Inference (Gemma 2 2B IT int4) + JSON parsing
  implementation(libs.mediapipe.tasks.genai)
  implementation(libs.kotlinx.serialization.json)

  // Prompt E1-E2: On-device email tracking (Gmail OAuth AppAuth, Outlook MSAL, IMAP Jakarta Mail, Keystore EncryptedSharedPreferences)
  implementation(libs.appauth)
  implementation(libs.msal) {
    exclude(group = "com.microsoft.device.display", module = "display-mask")
  }
  implementation(libs.jakarta.mail)
  implementation(libs.jakarta.activation)
  implementation(libs.androidx.security.crypto)
}
