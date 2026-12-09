plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "id.arrumy.musemulti"
    compileSdk = 36

    defaultConfig {
        applicationId = "id.arrumy.musemulti"
        minSdk = 28 // setDataDirectorySuffix butuh API 28+
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0"
    }

    signingConfigs {
        // Keystore rilis TIDAK ada di repo. Di GitHub Actions, keystore didekode
        // dari GitHub Secrets ke berkas, lalu env KEYSTORE_FILE dkk. diisi workflow.
        // Bila env tidak ada (build lokal), rilis tetap bisa dirakit tanpa tanda tangan.
        create("release") {
            val keystoreFile = System.getenv("KEYSTORE_FILE")
            // Hanya isi bila berkas keystore BENAR-BENAR ADA (bukan sekadar env terisi).
            // Workflow selalu mengeset KEYSTORE_FILE walau secret belum ada — tanpa
            // cek exists() di sini, Gradle gagal saat menandatangani (bug yang
            // ditemukan pemeriksa 10 Des 04:54).
            if (!keystoreFile.isNullOrBlank() && file(keystoreFile).exists()) {
                storeFile = file(keystoreFile)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
                enableV1Signing = true
                enableV2Signing = true
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false // sengaja mati: kode tetap bisa diaudit dari APK
            isShrinkResources = false
            // Tanda tangan hanya bila keystore tersedia (CI) DAN berkasnya ada.
            // Tanpa keystore, rilis dirakit tanpa tanda tangan (bukan gagal build).
            val keystoreFileEnv = System.getenv("KEYSTORE_FILE")
            if (!keystoreFileEnv.isNullOrBlank() && file(keystoreFileEnv).exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            applicationIdSuffix = ".debug"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        buildConfig = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    // Jsoup — HANYA untuk parse HTML halaman Pemakaian Muse (baca token, tanpa injeksi).
    implementation("org.jsoup:jsoup:1.18.3")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.0.4")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jsoup:jsoup:1.18.3")
}
