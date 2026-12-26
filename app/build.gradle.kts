import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val version = Properties().apply { rootProject.file("version.properties").inputStream().use(::load) }
val signing = listOf("MZ_KEYSTORE_PATH", "MZ_KEYSTORE_PASSWORD", "MZ_KEY_ALIAS", "MZ_KEY_PASSWORD")
    .associateWith { providers.environmentVariable(it).orNull?.takeIf(String::isNotBlank) }
val signed = signing.values.all { it != null }
if (providers.gradleProperty("requireReleaseSigning").orNull == "true") {
    require(signed) { "Release signing requires all four MZ_KEYSTORE_* / MZ_KEY_* environment values." }
    require(file(signing.getValue("MZ_KEYSTORE_PATH")!!).isFile) { "Release keystore is missing." }
}
android {
    namespace = "it.mz.client"
    compileSdk = 36
    buildToolsVersion = "36.0.0"
    defaultConfig {
        applicationId = "io.github.lucanori.mzandroidclient"
        minSdk = 26
        targetSdk = 36
        versionCode = version.getProperty("versionCode").toInt()
        versionName = version.getProperty("versionName")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    if (signed) signingConfigs.create("distribution") {
        storeFile = file(signing.getValue("MZ_KEYSTORE_PATH")!!)
        storeType = "PKCS12"
        storePassword = signing.getValue("MZ_KEYSTORE_PASSWORD")
        keyAlias = signing.getValue("MZ_KEY_ALIAS")
        keyPassword = signing.getValue("MZ_KEY_PASSWORD")
    }
    buildTypes {
        debug { applicationIdSuffix = ".debug" }
        release { if (signed) signingConfig = signingConfigs.getByName("distribution"); isMinifyEnabled = false }
    }
    buildFeatures { compose = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

dependencies {
    implementation(project(":core"))
    implementation(platform("androidx.compose:compose-bom:2025.10.00"))
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.work:work-runtime-ktx:2.10.5")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    androidTestImplementation(platform("androidx.compose:compose-bom:2025.10.00"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    androidTestImplementation("com.squareup.okhttp3:okhttp-tls:4.12.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
