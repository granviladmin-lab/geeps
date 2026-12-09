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
        versionCode = 3
        versionName = "2.1"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("org.osmdroid:osmdroid-android:6.1.20")
}
