plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  id("com.google.gms.google-services")
}

android {
  namespace = "com.example"
  compileSdk { version = release(36) { minorApiLevel = 1 } }

  defaultConfig {
    applicationId = "com.aistudio.amanvoice.qrmxkp"
    minSdk = 24
    targetSdk = 36
    versionCode = 13
    versionName = "0.10.1"
    // A personal build can bake the user's own Gemini key in (-Paman.geminiKey=...).
    // Public builds pass nothing, so the field stays empty and the app asks for a key.
    val bakedGeminiKey = (project.findProperty("aman.geminiKey") as String?).orEmpty()
    buildConfigField("String", "GEMINI_API_KEY", "\"$bakedGeminiKey\"")
    // Supabase project for Aman (the publishable key is meant to be public; row level
    // security on the tables is what protects the data).
    buildConfigField("String", "SUPABASE_URL", "\"https://tgbhpzaetkereskmpofl.supabase.co\"")
    buildConfigField(
      "String",
      "SUPABASE_ANON_KEY",
      "\"sb_publishable_4mO-m5qn9cOOB-v5svFn8w_AIMEJzxY\""
    )
    ndk {
      // The recogniser ships native libraries; phones are arm, so skip the emulator ABIs
      // unless a test build asks for them (-Paman.abis=arm64-v8a,x86_64).
      val requested = (project.findProperty("aman.abis") as String?)
        ?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }
        ?: listOf("arm64-v8a", "armeabi-v7a")
      abiFilters += requested
    }

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

  }

  // Release signing reads KEYSTORE_PATH / STORE_PASSWORD / KEY_PASSWORD from the environment.
  // CI only builds the debug variant, which uses the debug keystore created by the workflow.
  signingConfigs {
    create("release") {
      val keystorePath = System.getenv("KEYSTORE_PATH") ?: "${rootDir}/my-upload-key.jks"
      storeFile = file(keystorePath)
      storePassword = System.getenv("STORE_PASSWORD")
      keyAlias = "upload"
      keyPassword = System.getenv("KEY_PASSWORD")
    }
    create("debugConfig") {
      storeFile = file("${rootDir}/debug.keystore")
      storePassword = "android"
      keyAlias = "androiddebugkey"
      keyPassword = "android"
      storeType = "PKCS12"
    }
  }

  buildTypes {
    release {
      isCrunchPngs = false
      isMinifyEnabled = true
      isShrinkResources = true
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      signingConfig = signingConfigs.getByName("release")
    }
    debug {
      signingConfig = signingConfigs.getByName("debugConfig")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }
  testOptions {
    unitTests {
      isIncludeAndroidResources = true
    }
  }
  buildFeatures {
    compose = true
    buildConfig = true
    aidl = true
  }
  testOptions { unitTests { isIncludeAndroidResources = true } }
  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }
  packaging {
    jniLibs {
      useLegacyPackaging = false
    }
    resources {
      excludes += setOf(
        "META-INF/LICENSE.md",
        "META-INF/LICENSE-notice.md",
        "META-INF/NOTICE.md",
        "META-INF/versions/9/OSGI-INF/MANIFEST.MF",
        "META-INF/DEPENDENCIES"
      )
    }
  }
}

dependencies {
  implementation(platform(libs.androidx.compose.bom))
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.graphics.path)
  implementation(libs.androidx.datastore.preferences)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.navigation.compose)
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)

  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  implementation(platform("com.google.firebase:firebase-bom:33.7.0"))
  implementation("com.google.firebase:firebase-auth")
  implementation(libs.okhttp)
  implementation(libs.onnxruntime.android)
  // On-device Arabic speech recognition for live keyword alerts (Apache-2.0).
  // The AAR is vendored in app/libs so a build never depends on Maven Central for it
  // (Maven Central answered 429 once and failed the whole build).
  implementation(files("libs/vosk-android-0.3.47.aar"))
  // Vosk's classes extend JNA types, so the JNA Android AAR has to be on the classpath.
  implementation("net.java.dev.jna:jna:5.13.0@aar")
  // In-app ADB (wireless-debugging pairing + shell) — vendored from adb-kt (Apache-2.0).
  implementation("com.squareup.okio:okio:3.18.1")
  implementation("org.bouncycastle:bcprov-jdk18on:1.85")
  implementation("org.bouncycastle:bcpkix-jdk18on:1.85")
  implementation("org.bouncycastle:bctls-jdk18on:1.85")
  implementation("com.github.rhythmcache:spake2-kt:v1.0.2")
  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)
  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.espresso.core)
  androidTestImplementation(libs.androidx.junit)
  androidTestImplementation(libs.androidx.runner)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
  debugImplementation(libs.androidx.compose.ui.tooling)
  "ksp"(libs.androidx.room.compiler)
}

// Unit tests that render real screens (screenshot checks) need more heap than the
// 512 MB default; keep them single-threaded on small CI boxes.
tasks.withType<Test>().configureEach {
  maxHeapSize = "820m"
  jvmArgs("-XX:+UseSerialGC", "-XX:ActiveProcessorCount=1")
}
