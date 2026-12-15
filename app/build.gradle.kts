plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.g.celestepad"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.celestepad"  // v1.x와 같은 앱 ID 유지(덮어 설치)
        minSdk = 26
        targetSdk = 34
        versionCode = 26  // 이전 버전보다 커야 덮어 설치됨
        versionName = "3.8.1"
    }

    // 고정 서명 키: 다음 버전도 지우지 않고 덮어 설치 가능
    signingConfigs {
        create("fixed") {
            storeFile = file("celestepad.jks")
            storePassword = "celestepad"
            keyAlias = "celestepad"
            keyPassword = "celestepad"
        }
    }
    buildTypes {
        getByName("debug") { signingConfig = signingConfigs.getByName("fixed") }
        getByName("release") {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("fixed")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    implementation("org.lsposed.hiddenapibypass:hiddenapibypass:4.3")
}
