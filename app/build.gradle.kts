import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

/** The signing key: from keystore.properties on your own computer, or from the environment on GitHub (docs/RELEASING.md). */
val signing = Properties().apply {
    rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
    mapOf("storeFile" to "KEYSTORE_FILE", "storePassword" to "KEYSTORE_PASSWORD", "keyAlias" to "KEY_ALIAS", "keyPassword" to "KEY_PASSWORD").mapValues { System.getenv(it.value).orEmpty() }.takeIf { e -> e.values.all { it.isNotEmpty() } }?.forEach { (k, v) -> setProperty(k, v) }
}

val version = Properties().apply { rootProject.file("version.properties").inputStream().use { load(it) } }
/** How many commits there are. Without git, such as in a downloaded copy of the source, it's 1. */
val commits = providers.exec { commandLine("git", "rev-list", "--count", "HEAD"); isIgnoreExitValue = true; workingDir = rootDir }.standardOutput.asText.map { it.trim().toIntOrNull() ?: 1 }
val number = providers.environmentVariable("VERSION_CODE").map { it.toInt() }.orElse(commits).get()

android {
    namespace = "com.riyadm.flowrivo"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        applicationId = "com.riyadm.Flowrivo"
        minSdk = 27
        targetSdk = 36
        versionCode = number
        versionName = "${version["major"]}.${version["minor"]}.$number"
        buildConfigField("String", "REPO", "\"riyadmondol2006/Flowrivo\"")
        // -PidSuffix=.test installs next to the normal app
        (findProperty("idSuffix") as String?)?.let { applicationIdSuffix = it }
    }
    signingConfigs {
        if (signing.isNotEmpty()) create("release") {
            storeFile = rootProject.file(signing.getProperty("storeFile")); storePassword = signing.getProperty("storePassword")
            keyAlias = signing.getProperty("keyAlias"); keyPassword = signing.getProperty("keyPassword")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }
    buildFeatures { compose = true; aidl = true; buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17; isCoreLibraryDesugaringEnabled = false }
    packaging { resources.excludes += setOf("META-INF/{AL2.0,LGPL2.1}", "META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/versions/**") }
    testOptions { unitTests.isReturnDefaultValues = true }
    lint { checkReleaseBuilds = false; abortOnError = true; checkDependencies = true; disable += "WrongConstant"; warning += "MissingTvBanner" }
}

kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17); freeCompilerArgs.addAll("-opt-in=androidx.compose.material3.ExperimentalMaterial3Api", "-opt-in=androidx.compose.foundation.ExperimentalFoundationApi", "-opt-in=androidx.compose.foundation.layout.ExperimentalLayoutApi", "-opt-in=kotlinx.coroutines.ExperimentalCoroutinesApi", "-opt-in=kotlinx.coroutines.FlowPreview") } }

dependencies {
    implementation(project(":core"))
    implementation(libs.coroutines.android)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui); implementation(libs.compose.foundation); implementation(libs.compose.material3); implementation(libs.compose.icons)
    implementation(libs.compose.tooling.preview); debugImplementation(libs.compose.tooling)
    implementation(libs.activity.compose); implementation(libs.lifecycle.compose); implementation(libs.lifecycle.viewmodel.compose); implementation(libs.lifecycle.service)
    implementation(libs.core.ktx); implementation(libs.glance); implementation(libs.work); implementation(libs.okhttp); implementation(libs.jsoup)
    implementation(libs.shizuku.api); implementation(libs.shizuku.provider); implementation(libs.dadb); implementation(libs.beanshell)
    implementation(libs.osmdroid); implementation(libs.coil.compose); implementation(libs.zxing); implementation(libs.biometric)
    implementation(libs.camera.camera2); implementation(libs.camera.lifecycle); implementation(libs.camera.view); implementation(libs.reorderable); implementation(libs.navigation.compose)
    implementation(libs.apksig) // Signs exported apps on the phone. Apache 2.0
    testImplementation(libs.junit)
}
