import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val signingPropsFile = rootProject.file("signing.properties")
val signingProps = Properties().apply {
    if (signingPropsFile.exists()) {
        signingPropsFile.inputStream().use { load(it) }
    }
}

fun signingProp(name: String, envName: String = name): String? {
    return signingProps.getProperty(name)?.takeIf { it.isNotBlank() }
        ?: System.getenv(envName)?.takeIf { it.isNotBlank() }
}

android {
    namespace = "io.github.kerneldroid.hyperflow"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "io.github.kerneldroid.hyperflow"
        minSdk = 29
        targetSdk = 36
        versionCode = 13
        versionName = "1.9.0"
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    signingConfigs {
        create("release") {
            val storePath = signingProp("KEYSTORE_FILE")
            val storePass = signingProp("KEYSTORE_PASSWORD", "HYPERFLOW_KEYSTORE_PASSWORD")
            val alias = signingProp("KEYSTORE_ALIAS", "HYPERFLOW_KEY_ALIAS")
            val aliasPass = signingProp("KEYSTORE_ALIAS_PASSWORD", "HYPERFLOW_KEY_PASSWORD")
            val resolvedFile = storePath?.let { rootProject.file(it) }
                ?: rootProject.file("keystore/hyperflow-release.jks").takeIf { it.exists() }
            if (resolvedFile != null && resolvedFile.exists() && !storePass.isNullOrBlank() && !alias.isNullOrBlank() && !aliasPass.isNullOrBlank()) {
                storeFile = resolvedFile
                storePassword = storePass
                keyAlias = alias
                keyPassword = aliasPass
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            val relSigning = signingConfigs.getByName("release")
            if (relSigning.storeFile != null) {
                signingConfig = relSigning
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        aidl = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    val miuixVersion = "0.9.5-rc03"
    val shizukuVersion = "13.1.5"

    implementation("androidx.core:core-ktx:1.19.0")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.navigationevent:navigationevent-compose:1.2.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.0")
    implementation("androidx.datastore:datastore-preferences:1.1.7")

    implementation("androidx.compose.ui:ui:1.13.0-rc01")
    implementation("androidx.compose.foundation:foundation:1.13.0-rc01")
    implementation("androidx.compose.animation:animation:1.13.0-rc01")

    implementation("top.yukonga.miuix.kmp:miuix-ui:$miuixVersion")
    implementation("top.yukonga.miuix.kmp:miuix-preference:$miuixVersion")

    implementation("dev.rikka.shizuku:api:$shizukuVersion")
    implementation("dev.rikka.shizuku:provider:$shizukuVersion")
    implementation("org.lsposed.hiddenapibypass:hiddenapibypass:6.1")

    testImplementation("junit:junit:4.13.2")
}
