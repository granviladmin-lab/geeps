plugins {
    id("com.android.application")
}

android {
    namespace = "app.geeps"
    compileSdk = 37

    defaultConfig {
        applicationId = "app.geeps"
        minSdk = 26
        targetSdk = 36
        versionCode = 2
        versionName = "2.0"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("org.osmdroid:osmdroid-android:6.1.20")
}
