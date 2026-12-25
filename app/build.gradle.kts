plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.roborazzi)
  alias(libs.plugins.secrets)
}

android {
  namespace = "com.example"
  compileSdk { version = release(36) { minorApiLevel = 1 } }

  defaultConfig {
    applicationId = "com.aistudio.notes.rkfymq"
    minSdk = 24
    targetSdk = 36
    val appBuildNumber = (System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull())
      ?: (project.findProperty("buildNumber")?.toString()?.toIntOrNull())
      ?: 1
    versionCode = appBuildNumber
    versionName = "1.2.0"

    buildConfigField("String", "APP_BUILD_NUMBER", "\"$appBuildNumber\"")
    buildConfigField("String", "APP_RELEASE_LABEL", "\"PINotes v1.2.0 (Build #$appBuildNumber)\"")
    buildConfigField("String", "APP_RELEASE_TAG", "\"PINotes-v1.2.0.$appBuildNumber\"")

    fun optBuildProp(vararg names: String): String {
      for (n in names) {
        val envVal = System.getenv(n)?.trim()
        if (!envVal.isNullOrEmpty()) return envVal
        val propVal = project.findProperty(n)?.toString()?.trim()
        if (!propVal.isNullOrEmpty()) return propVal
      }
      return ""
    }
    fun escapeBuildConfigStr(s: String): String = s.replace("\\", "\\\\").replace("\"", "\\\"")

    buildConfigField("String", "REGISTRY_FIREBASE_API_KEY", "\"${escapeBuildConfigStr(optBuildProp("REGISTRY_FIREBASE_API_KEY", "VITE_REGISTRY_FIREBASE_API_KEY"))}\"")
    buildConfigField("String", "REGISTRY_FIREBASE_APP_ID", "\"${escapeBuildConfigStr(optBuildProp("REGISTRY_FIREBASE_APP_ID", "VITE_REGISTRY_FIREBASE_APP_ID"))}\"")
    buildConfigField("String", "REGISTRY_FIREBASE_PROJECT_ID", "\"${escapeBuildConfigStr(optBuildProp("REGISTRY_FIREBASE_PROJECT_ID", "VITE_REGISTRY_FIREBASE_PROJECT_ID"))}\"")
    buildConfigField("String", "REGISTRY_FIREBASE_STORAGE_BUCKET", "\"${escapeBuildConfigStr(optBuildProp("REGISTRY_FIREBASE_STORAGE_BUCKET", "VITE_REGISTRY_FIREBASE_STORAGE_BUCKET"))}\"")

    buildConfigField("String", "DEFAULT_FIREBASE_API_KEY", "\"${escapeBuildConfigStr(optBuildProp("DEFAULT_FIREBASE_API_KEY", "VITE_FIREBASE_API_KEY"))}\"")
    buildConfigField("String", "DEFAULT_FIREBASE_APP_ID", "\"${escapeBuildConfigStr(optBuildProp("DEFAULT_FIREBASE_APP_ID", "VITE_FIREBASE_APP_ID"))}\"")
    buildConfigField("String", "DEFAULT_FIREBASE_PROJECT_ID", "\"${escapeBuildConfigStr(optBuildProp("DEFAULT_FIREBASE_PROJECT_ID", "VITE_FIREBASE_PROJECT_ID"))}\"")
    buildConfigField("String", "DEFAULT_FIREBASE_STORAGE_BUCKET", "\"${escapeBuildConfigStr(optBuildProp("DEFAULT_FIREBASE_STORAGE_BUCKET", "VITE_FIREBASE_STORAGE_BUCKET"))}\"")

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }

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
    }
  }

  buildTypes {
    release {
      isCrunchPngs = false
      isMinifyEnabled = false
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      signingConfig = signingConfigs.getByName("release")
    }
    debug {
      signingConfig = signingConfigs.getByName("debugConfig")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }
  buildFeatures {
    compose = true
    buildConfig = true
  }
  testOptions { unitTests { isIncludeAndroidResources = true } }
}

// Configure the Secrets Gradle Plugin to use .env and .env.example files
// to match the convention used in Web projects.
secrets {
  propertiesFileName = ".env"
  defaultPropertiesFileName = ".env.example"
}

// Some unused dependencies are commented out below instead of being removed.
// This makes it easy to add them back in the future if needed.
dependencies {
  implementation(platform(libs.androidx.compose.bom))
  implementation(platform(libs.firebase.bom))
  // implementation(libs.accompanist.permissions)
  implementation(libs.androidx.activity.compose)
  // implementation(libs.androidx.camera.camera2)
  // implementation(libs.androidx.camera.core)
  // implementation(libs.androidx.camera.lifecycle)
  // implementation(libs.androidx.camera.view)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  // implementation(libs.androidx.datastore.preferences)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  // implementation(libs.androidx.navigation.compose)
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)
  implementation(libs.coil.compose)
  implementation(libs.converter.moshi)
  implementation(libs.firebase.auth)
  implementation(libs.firebase.firestore)
  implementation(libs.firebase.storage)
  // implementation(libs.firebase.ai)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.logging.interceptor)
  implementation(libs.moshi.kotlin)
  implementation(libs.okhttp)
  // implementation(libs.play.services.location)
  implementation(libs.retrofit)
  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)
  testImplementation(libs.roborazzi)
  testImplementation(libs.roborazzi.compose)
  testImplementation(libs.roborazzi.junit.rule)
  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.espresso.core)
  androidTestImplementation(libs.androidx.junit)
  androidTestImplementation(libs.androidx.runner)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
  debugImplementation(libs.androidx.compose.ui.tooling)
  "ksp"(libs.androidx.room.compiler)
  "ksp"(libs.moshi.kotlin.codegen)
}
