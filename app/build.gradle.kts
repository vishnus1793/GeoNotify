plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "com.geonotify.attendance"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.geonotify.attendance"
        minSdk = 29
        targetSdk = 34
        versionCode = 16
        versionName = "4.7.0"
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}

dependencies { implementation(files("libs/whatsapp.aar")); implementation("com.google.android.gms:play-services-location:21.3.0"); implementation("com.google.android.material:material:1.12.0"); implementation("androidx.core:core-ktx:1.13.1"); implementation("org.osmdroid:osmdroid-android:6.1.20") }
