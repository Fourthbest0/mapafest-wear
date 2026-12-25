plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "mx.mapafest.wear"
    compileSdk = 35

    defaultConfig {
        applicationId = "mx.mapafest.wear"
        minSdk = 30
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    // Pantalla (Compose para Wear OS)
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.wear.compose:compose-material:1.4.0")

    // Tile
    implementation("androidx.wear.tiles:tiles:1.4.1")
    implementation("androidx.wear.protolayout:protolayout:1.2.1")
    implementation("androidx.concurrent:concurrent-futures:1.2.0")

    // Avisos periódicos (WorkManager)
    implementation("androidx.work:work-runtime-ktx:2.9.1")

    // Data Layer: recibir la sesión que manda el celular
    implementation("com.google.android.gms:play-services-wearable:19.0.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // Pruebas unitarias de la lógica pura (tarea 4)
    testImplementation("junit:junit:4.13.2")
    // org.json real para probar el parseo de favoritos en JVM
    // (el del android.jar es un stub que no parsea nada)
    testImplementation("org.json:json:20240303")
}
