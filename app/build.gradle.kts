import com.google.gms.googleservices.GoogleServicesPlugin.MissingGoogleServicesStrategy
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Comparator
import java.util.HexFormat
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.roborazzi)
  alias(libs.plugins.secrets)
  alias(libs.plugins.google.services)
}

// Opt-in for unsigned CI evidence only. Default release signing remains unchanged.
val factoryUnsignedQaBundle = providers.gradleProperty("factoryUnsignedQaBundle").orNull == "true"
if (factoryUnsignedQaBundle) {
  require(listOf("KEYSTORE_PATH", "STORE_PASSWORD", "KEY_PASSWORD").none { System.getenv(it) != null }) {
    "Unsigned QA must not run with a configured release signer"
  }
}

// Robolectric 4.16.1's existing API 28/34/35 preinstrumented SDKs, resolved by
// the ordinary Gradle Maven Central dependency cache instead of a test-process
// network fetch. Pin digests from both official Maven Central HTTPS endpoints.
// This configuration is not part of any Android runtime or release classpath.
val robolectricSdkPins = mapOf(
  "9-robolectric-4913185-2-i7" to "24687b9ea919eb20f5e27e47274f2aa711e98eb332d4769d34044a3b4952a71393831d0a3f61ba726dc8fe220673a76138c11a0716f304999e5b029146fe88eb",
  "14-robolectric-10818077-i7" to "7cdc0b1306e7865f1acd25a363073149654caee5b8e278c5ae37ff4724185724eff39f0b0111800b521e640bb28698d9d2e655134a801569a0f07470e7b5f455",
  "15-robolectric-13954326-i7" to "5fc64ffccf4788154162686b3966ddd63abea8326542c465e2a7f0129fc92770d0e1e8ddcfabd7f1500e491ec02e3b4104b9e51b61fccd9cf08006c9dc02987c"
)
// Separate configurations prevent Gradle's normal module-version conflict
// resolution from selecting only the newest android-all-instrumented SDK.
val robolectricSdkJars = robolectricSdkPins.keys.map { version ->
  configurations.create("robolectricSdkJar" + version.substringBefore('-')) {
    isCanBeConsumed = false
    isCanBeResolved = true
    isTransitive = false
  }.also { configuration ->
    dependencies.add(configuration.name, "org.robolectric:android-all-instrumented:$version@jar")
  }
}

abstract class PrepareRobolectricSdkJars : DefaultTask() {
  @get:InputFiles
  @get:PathSensitive(PathSensitivity.NAME_ONLY)
  abstract val jars: ConfigurableFileCollection

  @get:Input
  abstract val digests: MapProperty<String, String>

  @get:OutputDirectory
  abstract val destination: DirectoryProperty

  @TaskAction
  fun prepare() {
    val expected = digests.get()
    val resolved = jars.files
    check(resolved.size == expected.size && resolved.map { it.name }.toSet() == expected.keys) {
      "Unexpected Robolectric SDK JAR set"
    }
    val output = destination.get().asFile.toPath()
    Files.createDirectories(output.parent)
    val temporary = Files.createTempDirectory(output.parent, ".robolectric-sdk-")
    try {
      for (input in resolved) {
        val copied = temporary.resolve(input.name)
        check(input.isFile && input.length() > 0) { "Missing Robolectric SDK: ${input.name}" }
        Files.copy(input.toPath(), copied)
        val hash = MessageDigest.getInstance("SHA-512")
        Files.newInputStream(copied).use { stream ->
          val buffer = ByteArray(64 * 1024)
          while (true) {
            val count = stream.read(buffer)
            if (count < 0) break
            hash.update(buffer, 0, count)
          }
        }
        check(HexFormat.of().formatHex(hash.digest()) == expected.getValue(input.name)) {
          "Robolectric SDK SHA-512 mismatch: ${input.name}"
        }
      }
      // Never expose partial downloads. Replace only this task-owned directory,
      // including any stale files. A failed stage fails the dependent test task.
      deleteTree(output)
      Files.move(temporary, output, StandardCopyOption.ATOMIC_MOVE)
    } finally {
      deleteTree(temporary)
    }
  }

  private fun deleteTree(path: Path) {
    if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return
    Files.walk(path).use { paths ->
      paths.sorted(Comparator.reverseOrder()).forEach { Files.delete(it) }
    }
  }
}

val robolectricSdkDirectory = layout.buildDirectory.dir("verified-robolectric-sdk")
val prepareRobolectricSdkJars = tasks.register<PrepareRobolectricSdkJars>("prepareRobolectricSdkJars") {
  jars.from(robolectricSdkJars)
  digests.set(robolectricSdkPins.mapKeys { (version, _) -> "android-all-instrumented-$version.jar" })
  destination.set(robolectricSdkDirectory)
  // Recheck the exact bytes even when Gradle reuses a dependency cache.
  outputs.upToDateWhen { false }
}

android {
  namespace = "com.example"
  compileSdk { version = release(36) { minorApiLevel = 1 } }

  defaultConfig {
    applicationId = "com.aistudio.pdfunifier.bkmwzq"
    minSdk = 24
    targetSdk = 36
    versionCode = 1
    versionName = "1.0"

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
      isMinifyEnabled = true
      isShrinkResources = true
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      signingConfig = if (factoryUnsignedQaBundle) null else signingConfigs.getByName("release")
    }
    debug { signingConfig = signingConfigs.getByName("debugConfig") }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }
  buildFeatures {
    compose = true
    buildConfig = true
  }
  testOptions {
    unitTests {
      isIncludeAndroidResources = true
      all {
        it.dependsOn(prepareRobolectricSdkJars)
        it.inputs.dir(robolectricSdkDirectory).withPathSensitivity(PathSensitivity.RELATIVE)
        // Official Robolectric 4.16.1 local resolver, with no network fallback
        // for missing SDK files. This is the unchanged preinstrumented SDK.
        it.systemProperty("robolectric.dependency.dir", robolectricSdkDirectory.get().asFile.absolutePath)
        it.systemProperty("robolectric.usePreinstrumentedJars", "true")
      }
    }
  }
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

// Some unused dependencies are commented out below instead of being removed.
// This makes it easy to add them back in the future if needed.
dependencies {
  implementation(libs.material)
  implementation(libs.androidx.core.splashscreen)
  implementation(libs.pdfbox.android)
  implementation("androidx.exifinterface:exifinterface:1.4.2")
  implementation("com.google.mlkit:text-recognition:16.0.1")
  implementation(libs.play.services.ads)
  implementation(libs.user.messaging.platform)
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
  // implementation(libs.coil.compose)
  implementation(libs.converter.moshi)
  implementation(libs.firebase.ai)
  // Uncomment to use Firestore:
  // implementation(libs.firebase.firestore)

  // Uncomment ALL FOUR of the following dependencies together to use Firebase Auth and Google
  // Sign-In via Credential Manager:
  // implementation(libs.firebase.auth)
  // implementation(libs.androidx.credentials)
  // implementation(libs.androidx.credentials.play.services)
  // implementation(libs.googleid)
  implementation(libs.firebase.appcheck.recaptcha)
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
