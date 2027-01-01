import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val keystoreProps = Properties().apply {
    val propsFile = rootProject.file("keystore.properties")
    if (propsFile.isFile) {
        propsFile.inputStream().use(::load)
    }
}

val localProps = Properties().apply {
    val propsFile = rootProject.file("local.properties")
    if (propsFile.isFile) {
        propsFile.inputStream().use(::load)
    }
}

fun signingProp(propKey: String, envKey: String): String? =
    keystoreProps.getProperty(propKey)?.takeIf { it.isNotBlank() }
        ?: System.getenv(envKey)?.takeIf { it.isNotBlank() }

fun localBuildStringProp(propKey: String, envKey: String, fallback: String): String {
    val raw = localProps.getProperty(propKey)?.takeIf { it.isNotBlank() }
        ?: keystoreProps.getProperty(propKey)?.takeIf { it.isNotBlank() }
        ?: System.getenv(envKey)?.takeIf { it.isNotBlank() }
        ?: fallback
    return raw.trim().replace("\\", "\\\\").replace("\"", "\\\"")
}

android {
    namespace = "com.qqmusic.car"
    compileSdk = 35
    ndkVersion = "28.2.13676358"

    defaultConfig {
        applicationId = "com.qqmusic.car"
        minSdk = 29
        targetSdk = 34
        versionCode = 109
        versionName = "2.3.8"

        buildConfigField(
            "String",
            "CARPLAY_ACCESSORY_SERIAL",
            "\"${localBuildStringProp("carplay.serial", "QQCAR_CARPLAY_SERIAL", "00000000")}\"",
        )
        buildConfigField(
            "String",
            "CARPLAY_PRODUCT_PLAN_UID",
            "\"${localBuildStringProp("carplay.ppuid", "QQCAR_CARPLAY_PPUID", "0000000000000000")}\"",
        )
        buildConfigField(
            "String",
            "CARPLAY_MODEL",
            "\"${localBuildStringProp("carplay.model", "QQCAR_CARPLAY_MODEL", "CarHeadUnit")}\"",
        )
        buildConfigField(
            "String",
            "CARPLAY_MANUFACTURER",
            "\"${localBuildStringProp("carplay.manufacturer", "QQCAR_CARPLAY_MANUFACTURER", "Qitian")}\"",
        )
        buildConfigField(
            "String",
            "CARPLAY_VEHICLE_MAKE",
            "\"${localBuildStringProp("carplay.vehicleMake", "QQCAR_CARPLAY_VEHICLE_MAKE", "Generic")}\"",
        )
        buildConfigField(
            "String",
            "CARPLAY_FIRMWARE_VERSION",
            "\"${localBuildStringProp("carplay.firmwareVersion", "QQCAR_CARPLAY_FIRMWARE_VERSION", "1.0.0")}\"",
        )
        buildConfigField(
            "String",
            "UPDATE_PRIMARY_BASE_URL",
            "\"${localBuildStringProp("updater.primaryBaseUrl", "QQCAR_UPDATE_PRIMARY_BASE_URL", "")}\"",
        )
        buildConfigField(
            "String",
            "UPDATE_FALLBACK_R2_BASE_URL",
            "\"${localBuildStringProp("updater.fallbackR2BaseUrl", "QQCAR_UPDATE_FALLBACK_R2_BASE_URL", "")}\"",
        )
        buildConfigField(
            "String",
            "UPDATE_FALLBACK_WORKER_BASE_URL",
            "\"${localBuildStringProp("updater.fallbackWorkerBaseUrl", "QQCAR_UPDATE_FALLBACK_WORKER_BASE_URL", "")}\"",
        )

        ndk {
            abiFilters += listOf("arm64-v8a")
        }

        externalNativeBuild {
            cmake {
                arguments += listOf("-DANDROID_STL=none")
            }
        }
    }

    androidResources {
        localeFilters += listOf("zh", "zh-rCN", "en")
    }

    packaging {
        resources {
            excludes += setOf(
                "META-INF/AL2.0",
                "META-INF/LGPL2.1",
                "META-INF/*.kotlin_module",
                "META-INF/*.version",
                "META-INF/versions/9/OSGI-INF/MANIFEST.MF",
                "META-INF/CHANGES",
                "META-INF/README.md",
                "META-INF/proguard/**",
                "META-INF/com.android.tools/**",
                "DebugProbesKt.bin",
                "kotlin-tooling-metadata.json",
                "kotlin/**",
                // BouncyCastle 后量子密码 Picnic 查表与 X509 多语种消息（~1.24MB 零引用死资源）
                "org/bouncycastle/pqc/**",
                "org/bouncycastle/x509/**",
            )
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    signingConfigs {
        create("release") {
            val storePath = signingProp("storeFile", "QQCAR_KEYSTORE_PATH")
            if (storePath != null) {
                storeFile = file(storePath)
                storePassword = signingProp("storePassword", "QQCAR_KEYSTORE_PASSWORD")
                keyAlias = signingProp("keyAlias", "QQCAR_KEY_ALIAS")
                keyPassword = signingProp("keyPassword", "QQCAR_KEY_PASSWORD")
            }
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            val releaseSigning = signingConfigs.getByName("release")
            if (releaseSigning.storeFile != null) {
                signingConfig = releaseSigning
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    compileOnly(project(":hidden-api-stub"))
    implementation(platform("androidx.compose:compose-bom:2026.03.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.2")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.2")

    // Media3 playback + MediaSessionService + SimpleCache preloading
    implementation("androidx.media3:media3-exoplayer:1.8.0")
    implementation("androidx.media3:media3-datasource:1.8.0")
    implementation("androidx.media3:media3-database:1.8.0")
    implementation("androidx.media3:media3-session:1.8.0")

    // Network, image loading, encrypted session storage, local ADB self-updater (for Flyme Auto head units)
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("dev.mobile:dadb:2.0.0")
    implementation("io.coil-kt:coil-compose:2.4.0")
    implementation("androidx.security:security-crypto:1.1.0-alpha06")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")

    // 无线 CarPlay HAP/SRTP 加密底座（X25519 / Ed25519 / HKDF-SHA512 / ChaCha20-Poly1305）
    implementation("org.bouncycastle:bcprov-jdk18on:1.78.1")

    // JVM regression, concurrency & DSP stress tests (zero APK footprint)
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.7.3")
    testImplementation("org.json:json:20240303")
}
