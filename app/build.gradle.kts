plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.example.focuslauncher"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.example.focuslauncher"
        minSdk = 26
        targetSdk = 34
        // เลขเวอร์ชันเพิ่มทุกครั้งที่ GitHub build ใหม่
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "1." + (System.getenv("GITHUB_RUN_NUMBER") ?: "0")
    }
    // ใช้กุญแจเซ็นดอกเดิมทุกครั้ง จะได้ติดตั้งทับเวอร์ชันเก่าได้
    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
