plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.bigbahar.kiosklauncher"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.bigbahar.kiosklauncher"
        minSdk = 26
        targetSdk = 34
        versionCode = 11
        versionName = "1.0.10"
    }
    testOptions { unitTests { isIncludeAndroidResources = true } }
    buildTypes { release { isMinifyEnabled = false } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("io.github.iamr0s:Dhizuku-API:2.5.3") // last version built for Java 17 or older
    implementation("org.lsposed.hiddenapibypass:hiddenapibypass:4.3")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.12.2")
}
