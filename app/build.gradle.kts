import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.describee.sgradiostations"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.describee.sgradiostations"
        minSdk = 26
        targetSdk = 36
        versionCode = 11
        versionName = "1.10"
    }
    // Signing key is never committed. Set it in keystore.properties (gitignored, project root)
    // or the SGRADIO_KEYSTORE_FILE / SGRADIO_KEYSTORE_PASSWORD / SGRADIO_KEY_ALIAS / SGRADIO_KEY_PASSWORD env vars.
    val ks = Properties().apply {
        rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use { this.load(it) }
    }
    fun signing(prop: String, env: String): String? = ks.getProperty(prop) ?: System.getenv(env)
    val storePath = signing("storeFile", "SGRADIO_KEYSTORE_FILE")
    signingConfigs {
        if (storePath != null) create("release") {
            storeFile = rootProject.file(storePath)
            storePassword = signing("storePassword", "SGRADIO_KEYSTORE_PASSWORD")
            keyAlias = signing("keyAlias", "SGRADIO_KEY_ALIAS")
            keyPassword = signing("keyPassword", "SGRADIO_KEY_PASSWORD")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
                ?: signingConfigs.getByName("debug").also { logger.warn("No signing key set: release build uses the debug key") }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    val media3 = "1.5.1"
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-session:$media3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("com.google.guava:guava:33.3.1-android")
}
