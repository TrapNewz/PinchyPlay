plugins {
    alias(libs.plugins.android)
    alias(libs.plugins.compose)
    alias(libs.plugins.serialization)
}

android {
    namespace = "com.trapnewz.rusttube"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "com.trapnewz.rusttube"
        minSdk = 26
        targetSdk = 36
        versionCode = 8
        versionName = "0.4.3"
        // For trying things out, see Trial.kt.
        buildConfigField("int", "TRY_BREAKS", (findProperty("tryBreaks") ?: "0").toString())
        buildConfigField("int", "TRY_REFUSED", (findProperty("tryRefused") ?: "0").toString())
        buildConfigField("int", "TRY_TIMES", (findProperty("tryTimes") ?: "0").toString())
    }

    // The key is only on GitHub. Without it the app gets the usual one for trying things out.
    val key = System.getenv("ANDROID_KEY_FILE")?.let(::File)?.takeIf { it.exists() }
    if (key != null) {
        signingConfigs.create("release") {
            storeFile = key
            storePassword = System.getenv("ANDROID_KEY_PASSWORD")
            keyAlias = "rusttube"
            keyPassword = System.getenv("ANDROID_KEY_PASSWORD")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard.pro")
            signingConfig = signingConfigs.getByName(if (key != null) "release" else "debug")
        }
    }

    buildFeatures.buildConfig = true

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // The letters and the translations of the iPhone app
    sourceSets["main"].assets.srcDir("../../app/Resources")

    // Names what is inside, for Google only. Nobody else can read it.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    packaging.resources.excludes += setOf("META-INF/*.version", "META-INF/{AL2.0,LGPL2.1}", "kotlin/**", "DebugProbesKt.bin")
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.icons)
    implementation(libs.activity.compose)
    implementation(libs.core)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.hls)
    implementation(libs.media3.session)
    implementation(libs.media3.compose)
    implementation(libs.okhttp)
    implementation(libs.coil.compose)
    implementation(libs.coil.network)
    implementation(libs.serialization)
    implementation(libs.coroutines)
    testImplementation(libs.junit)
}
