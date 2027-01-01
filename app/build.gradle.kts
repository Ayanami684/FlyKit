plugins {
    id("com.android.application") version "9.4.1"
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.20"
}

android {
    namespace = "io.github.aiexile.flykit"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "io.github.aiexile.flykit"
        minSdk = 37
        targetSdk = 37
        versionCode = 26
        versionName = "0.7.13"
    }
    buildTypes.getByName("debug").isDebuggable = false
    // Opt in only for a sideloadable test release. Do not use the debug key for distribution.
    if (providers.gradleProperty("demoSigning").orNull == "true") {
        buildTypes.getByName("release").signingConfig = signingConfigs.getByName("debug")
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
    }
}

dependencies {
    implementation("io.github.itoseo:coui:0.0.1-alpha24")
    implementation("io.github.itoseo:coui-icons:0.0.1-alpha24")
    implementation("top.yukonga.miuix.kmp:miuix-nav:0.9.5-rc06")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.recyclerview:recyclerview:1.3.0")
    compileOnly("io.github.libxposed:api:102.0.0")
    implementation("io.github.libxposed:service:102.0.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.18")
}
