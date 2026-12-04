plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Chiave di firma stabile, tenuta fuori dal repository.
// In locale: esporta FIRMA_PASSWORD e metti il file .jks in app/.
// Su GitHub: secret FIRMA_BASE64 (il .jks in base64) e secret FIRMA_PASSWORD.
// Senza chiave la build usa un certificato di debug temporaneo, diverso a ogni
// compilazione: l'APK si installa solo dopo aver disinstallato il precedente.
val chiaveFirma = file("firma-lettore.jks")
val passwordFirma: String? = System.getenv("FIRMA_PASSWORD")
val firmaDisponibile = chiaveFirma.exists() && !passwordFirma.isNullOrBlank()

android {
    namespace = "com.davideferri.lettore"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.davideferri.lettore"
        minSdk = 26
        targetSdk = 35
        versionCode = 8
        versionName = "1.7"
    }

    signingConfigs {
        if (firmaDisponibile) {
            create("lettore") {
                storeFile = chiaveFirma
                storePassword = passwordFirma
                keyAlias = "lettore"
                keyPassword = passwordFirma
            }
        }
    }

    buildTypes {
        debug {
            if (firmaDisponibile) {
                signingConfig = signingConfigs.getByName("lettore")
            }
        }
        release {
            if (firmaDisponibile) {
                signingConfig = signingConfigs.getByName("lettore")
            }
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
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
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    // Estrazione del testo dai PDF per la lettura karaoke.
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
}
