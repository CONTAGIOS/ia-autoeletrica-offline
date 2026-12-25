import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
  id("com.android.application")
  id("org.jetbrains.kotlin.plugin.compose")
}

android {
  namespace = "io.github.contagios.iaauto"
  compileSdk { this.version = release(37) { minorApiLevel = 1 } }

  defaultConfig {
    applicationId = "io.github.contagios.iaauto.lab"
    minSdk = 31          // Android 12, mesmo mínimo do AI Edge Gallery; o S20 FE está no Android 13
    targetSdk = 35
    versionCode = 1
    versionName = "0.1.0-lab"
    ndk { abiFilters += listOf("arm64-v8a") }
  }

  buildTypes {
    debug { isMinifyEnabled = false }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }
  buildFeatures { compose = true }
  packaging { jniLibs { pickFirsts.add("**/liblitertlm_jni.so") } }
}

kotlin {
  compilerOptions {
    jvmTarget.set(JvmTarget.JVM_11)
    freeCompilerArgs.addAll("-Xskip-metadata-version-check")
  }
}

dependencies {
  implementation("androidx.core:core-ktx:1.15.0")
  implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
  implementation("androidx.activity:activity-compose:1.10.1")
  implementation(platform("androidx.compose:compose-bom:2026.12.00"))
  implementation("androidx.compose.ui:ui")
  implementation("androidx.compose.material3:material3")
  implementation("com.google.ai.edge.litertlm:litertlm-android:0.21.0")
  implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

  testImplementation("junit:junit:4.13.2")
}
