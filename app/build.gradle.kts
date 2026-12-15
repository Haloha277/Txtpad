import com.google.gms.googleservices.GoogleServicesPlugin.MissingGoogleServicesStrategy
import java.io.ByteArrayOutputStream
import javax.inject.Inject

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.secrets)
  alias(libs.plugins.google.services)
  alias(libs.plugins.kotlin.serialization)
}

android {
  namespace = "com.example"
  compileSdk { version = release(36) { minorApiLevel = 1 } }

  defaultConfig {
    applicationId = "com.aistudio.txtpad.kpvtzr"
    minSdk = 26
    targetSdk = 36
    versionCode = 1
    versionName = "1.0.0"

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }

  // Do not remove or modify these signingConfigs. They are necessary for building, installing,
  // and updating Android apps in AI Studio.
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
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
      signingConfig = signingConfigs.getByName("release")
    }
    debug {
      // Do not remove or modify this signingConfig assignment. It is necessary for Android apps in
      // AI Studio.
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
  dependenciesInfo {
    includeInApk = false
    includeInBundle = true
  }
}

// Configure the Secrets Gradle Plugin to use .env and .env.example files
// to match the convention used in Web projects.
secrets {
  propertiesFileName = ".env"
  defaultPropertiesFileName = ".env.example"
  ignoreList.add("FIREBASE_APPCHECK_DEBUG_TOKEN")
}

googleServices { missingGoogleServicesStrategy = MissingGoogleServicesStrategy.WARN }

// Unused dependencies remain commented out for APK size and build speed optimization.
dependencies {
  implementation(platform(libs.androidx.compose.bom))
  // implementation(platform(libs.firebase.bom))
  // implementation(libs.accompanist.permissions)
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.biometric)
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
  implementation(libs.androidx.datastore.preferences)
  implementation(libs.androidx.documentfile)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.navigation.compose)
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)
  implementation(libs.androidx.work.runtime.ktx)
  // implementation(libs.coil.compose)
  // implementation(libs.converter.moshi)
  // implementation(libs.firebase.ai)
  // implementation(libs.firebase.firestore)
  // implementation(libs.firebase.auth)
  // implementation(libs.androidx.credentials)
  // implementation(libs.androidx.credentials.play.services)
  // implementation(libs.googleid)
  // implementation(libs.firebase.appcheck.recaptcha)
  // implementation(libs.firebase.appcheck.debug)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.kotlinx.serialization.json)
  implementation(libs.mcp.sdk.server)
  implementation(libs.ktor.server.cio)
  // implementation(libs.logging.interceptor)
  // implementation(libs.moshi.kotlin)
  // implementation(libs.okhttp)
  // implementation(libs.play.services.location)
  // implementation(libs.retrofit)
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
  // "ksp"(libs.moshi.kotlin.codegen)
}

abstract class CopyAndValidateApkTask : DefaultTask() {
  @get:InputDirectory
  abstract val apkOutputDir: DirectoryProperty

  @get:InputFile
  abstract val validationScript: RegularFileProperty

  @get:OutputFile
  abstract val destApkFile: RegularFileProperty

  @get:Internal
  abstract val workingDir: DirectoryProperty

  @get:Inject
  abstract val execOperations: ExecOperations

  @TaskAction
  fun execute() {
    val debugDir = apkOutputDir.get().asFile
    val sourceApk = debugDir
      .listFiles()
      ?.firstOrNull { it.isFile && it.extension == "apk" }
      ?: throw GradleException("No debug APK found in ${debugDir.absolutePath}")

    val destApk = destApkFile.get().asFile
    destApk.parentFile?.mkdirs()
    sourceApk.copyTo(destApk, overwrite = true)

    if (!destApk.exists() || destApk.length() <= 0L) {
      throw GradleException("Copied APK verification failed at ${destApk.absolutePath}")
    }

    logger.lifecycle(
      "[TxtPad Build Pipeline] Copied APK: ${sourceApk.absolutePath} -> ${destApk.absolutePath} (${destApk.length()} bytes)"
    )

    val scriptFile = validationScript.get().asFile
    if (scriptFile.exists()) {
      scriptFile.setExecutable(true)
      val outStream = ByteArrayOutputStream()
      val result = execOperations.exec {
        workingDir = this@CopyAndValidateApkTask.workingDir.get().asFile
        commandLine("bash", scriptFile.absolutePath, destApk.absolutePath)
        standardOutput = outStream
        errorOutput = outStream
        isIgnoreExitValue = true
      }
      logger.lifecycle(outStream.toString(Charsets.UTF_8).trim())
      if (result.exitValue != 0) {
        throw GradleException("APK validation script failed with exit code ${result.exitValue}")
      }
    }
  }
}

val copyAndValidateDebugApk by tasks.registering(CopyAndValidateApkTask::class) {
  group = "verification"
  description = "Copies generated debug APK to root build-outputs/app-debug.apk and validates the binary."
  dependsOn("packageDebug")
  mustRunAfter("assembleDebug")
  apkOutputDir.set(layout.buildDirectory.dir("outputs/apk/debug"))
  validationScript.set(rootProject.layout.projectDirectory.file("scripts/validate_apk.sh"))
  destApkFile.set(rootProject.layout.projectDirectory.file("build-outputs/app-debug.apk"))
  workingDir.set(rootProject.layout.projectDirectory)
}

tasks.matching { it.name == "assembleDebug" }.configureEach {
  finalizedBy(copyAndValidateDebugApk)
}
