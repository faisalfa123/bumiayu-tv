import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val keystorePropsFile = rootProject.file("keystore/keystore.properties")
val keystoreProps = Properties().apply {
    if (keystorePropsFile.exists()) {
        keystorePropsFile.inputStream().use { load(it) }
    }
}

val rawKeystorePath = keystoreProps.getProperty("storeFile")?.takeIf { it.isNotBlank() }
    ?: System.getenv("BUMIAYU_KEYSTORE_PATH")?.takeIf { it.isNotBlank() }

val resolvedKeystoreFile: File? = rawKeystorePath?.let { path ->
    val direct = File(path)
    val repoRootCandidate = rootProject.projectDir.parentFile?.resolve(path)
    when {
        direct.isAbsolute -> direct
        rootProject.file(path).exists() -> rootProject.file(path)
        rootProject.file("keystore/$path").exists() -> rootProject.file("keystore/$path")
        repoRootCandidate != null && repoRootCandidate.exists() -> repoRootCandidate
        file(path).exists() -> file(path)
        else -> rootProject.file(path)
    }
}

val resolvedStorePassword = keystoreProps.getProperty("storePassword")?.takeIf { it.isNotBlank() }
    ?: System.getenv("BUMIAYU_KEYSTORE_PASSWORD")?.takeIf { it.isNotBlank() }

val resolvedKeyAlias = keystoreProps.getProperty("keyAlias")?.takeIf { it.isNotBlank() }
    ?: System.getenv("BUMIAYU_KEY_ALIAS")?.takeIf { it.isNotBlank() }

val resolvedKeyPassword = keystoreProps.getProperty("keyPassword")?.takeIf { it.isNotBlank() }
    ?: System.getenv("BUMIAYU_KEY_PASSWORD")?.takeIf { it.isNotBlank() }

val hasReleaseKeystore = resolvedKeystoreFile != null &&
    resolvedKeystoreFile.exists() &&
    !resolvedStorePassword.isNullOrBlank() &&
    !resolvedKeyAlias.isNullOrBlank() &&
    !resolvedKeyPassword.isNullOrBlank()

android {
    namespace = "com.bumiayu.tvlauncher"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.bumiayu.tvlauncher"
        minSdk = 21
        targetSdk = 33
        versionCode = 301
        versionName = "3.0.1"
    }

    signingConfigs {
        create("release") {
            storeType = "PKCS12"
            if (hasReleaseKeystore) {
                storeFile = resolvedKeystoreFile
                storePassword = resolvedStorePassword
                keyAlias = resolvedKeyAlias
                keyPassword = resolvedKeyPassword
            }
        }
    }

    splits {
        abi {
            isEnable = true
            reset()
            include("armeabi-v7a", "arm64-v8a", "x86", "x86_64")
            isUniversalApk = true
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (hasReleaseKeystore) {
                signingConfig = signingConfigs.getByName("release")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            if (hasReleaseKeystore) {
                signingConfig = signingConfigs.getByName("release")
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
}

dependencies {
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.media3:media3-exoplayer:1.3.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.3.1")
    implementation("androidx.media3:media3-exoplayer-dash:1.3.1")
    implementation("androidx.media3:media3-datasource-okhttp:1.3.1")
    implementation("androidx.media3:media3-ui:1.3.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.squareup.okhttp3:okhttp-dnsoverhttps:4.12.0")

    testImplementation("junit:junit:4.13.2")
}
