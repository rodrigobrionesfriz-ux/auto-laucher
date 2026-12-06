plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "cl.rodrigo.autolauncher"
    compileSdk = 34

    defaultConfig {
        applicationId = "cl.rodrigo.autolauncher"
        minSdk = 21
        // Solo ARM (la radio es ARM): evita sumar librerías de x86 al APK
        ndk { abiFilters += listOf("armeabi-v7a", "arm64-v8a") }
        targetSdk = 34
        val run = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
        versionCode = run
        versionName = "1.0.$run"
    }

    // Llave fija: todas las versiones se firman igual, así Android permite actualizar encima.
    // La llave va cifrada en el repo (release.jks.enc); GitHub la descifra con el secreto
    // KEYSTORE_PASSWORD. Sin ese secreto (compilando en otro equipo) se firma con la llave de pruebas.
    val ksPass: String? = System.getenv("KEYSTORE_PASSWORD")?.takeIf { it.isNotBlank() }
    signingConfigs {
        create("fija") {
            storeFile = file("release.jks")
            storePassword = ksPass
            keyAlias = "autolauncher"
            keyPassword = ksPass
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName(if (ksPass != null) "fija" else "debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    lint { abortOnError = false; checkReleaseBuilds = false }
}

dependencies {
    // Mapa OpenStreetMap (sin cuenta de Google)
    implementation("org.osmdroid:osmdroid-android:6.1.18")
    // Mapa vectorial: nombres de calles que se mantienen derechos al girar
    implementation("org.maplibre.gl:android-sdk:11.8.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
}
