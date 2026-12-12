plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val releaseStore = providers.environmentVariable("SENTINEL_KEYSTORE").orNull
val releaseStorePassword = providers.environmentVariable("SENTINEL_KEYSTORE_PASSWORD").orNull
val releaseAlias = providers.environmentVariable("SENTINEL_KEY_ALIAS").orNull
val releaseKeyPassword = providers.environmentVariable("SENTINEL_KEY_PASSWORD").orNull
val releaseSigningReady = listOf(releaseStore, releaseStorePassword, releaseAlias, releaseKeyPassword)
    .all { !it.isNullOrBlank() }
// Used by ephemeral signing tests only; the stable workflow builds the checked-in version.
val qualificationBuild = providers.environmentVariable("SENTINEL_QUALIFICATION_BUILD").orNull
    ?.toIntOrNull()?.also { require(it in 1..2100000000) }

android {
    namespace = "com.aivexus.ramsentinel"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.aivexus.ramsentinel"
        minSdk = 30
        targetSdk = 34
        manifestPlaceholders["sentinelLabel"] = "AIVEXUS RAM Sentinel"
        versionCode = qualificationBuild ?: 2
        versionName = "1.0.1"
    }

    if (releaseSigningReady) {
        signingConfigs.create("stableRelease") {
            storeFile = file(requireNotNull(releaseStore))
            storePassword = releaseStorePassword
            keyAlias = releaseAlias
            keyPassword = releaseKeyPassword
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (releaseSigningReady) signingConfig = signingConfigs.getByName("stableRelease")
        }
        debug {
            isMinifyEnabled = false
        }
        create("pilot") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".pilot"
            signingConfig = signingConfigs.getByName("debug")
            manifestPlaceholders["sentinelLabel"] = "RAM Sentinel Collaudo"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
}


// Never silently ship a debug-signed or unsigned release. Debug CI needs no secrets.
tasks.matching { it.name == "preReleaseBuild" }.configureEach {
    doFirst {
        check(releaseSigningReady) { "Stable Sentinel release signing is not configured." }
    }
}
