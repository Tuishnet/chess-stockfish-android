plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "lv.misha.chess"
    compileSdk = 37

    defaultConfig {
        applicationId = "lv.misha.chess"
        minSdk = 29
        targetSdk = 37
        versionCode = 7
        versionName = "1.6"
        ndk { abiFilters += "arm64-v8a" }
    }

    // Свой ключ: пути и пароли лежат вне проекта, в ~/.gradle/gradle.properties
    // (CHESS_STORE_FILE, CHESS_STORE_PASSWORD, CHESS_KEY_ALIAS, CHESS_KEY_PASSWORD).
    // Пока их нет — подписываем отладочным ключом.
    val storeFilePath = providers.gradleProperty("CHESS_STORE_FILE").orNull
    signingConfigs {
        if (storeFilePath != null) create("own") {
            storeFile = file(storeFilePath)
            storePassword = providers.gradleProperty("CHESS_STORE_PASSWORD").get()
            keyAlias = providers.gradleProperty("CHESS_KEY_ALIAS").getOrElse("chess")
            keyPassword = providers.gradleProperty("CHESS_KEY_PASSWORD")
                .orElse(providers.gradleProperty("CHESS_STORE_PASSWORD")).get()
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName(if (storeFilePath != null) "own" else "debug")
        }
    }

    // Бэкенд и Stockfish — исполняемые файлы под видом lib*.so.
    // Android разрешает запускать программы только из папки нативных библиотек,
    // поэтому их нужно распаковывать при установке.
    packaging {
        jniLibs { useLegacyPackaging = true }
    }

    buildFeatures { compose = true }
}

dependencies {
    val bom = platform("androidx.compose:compose-bom:2026.09.00")
    implementation(bom)
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
}
