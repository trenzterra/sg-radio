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
    signingConfigs {
        create("release") {
            storeFile = file("../sgradio.jks")
            storePassword = "REMOVED"
            keyAlias = "sgradio"
            keyPassword = "REMOVED"
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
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
