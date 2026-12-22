plugins { id("com.android.application") }

android {
    namespace = "jp.smdlab.puckphone.host"
    compileSdk = 36
    defaultConfig {
        applicationId = "jp.smdlab.puckphone.host"
        minSdk = 34
        targetSdk = 34
        versionCode = 1
        versionName = "0.1-spike"
        // The puck is arm64; the OpenCV package carries every ABI otherwise
        ndk { abiFilters += "arm64-v8a" }
    }
    // The pattern films' images, which the system's image tracking looks for
    sourceSets["main"].assets.srcDir("../docs/film_patterns")
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":sdk"))
    implementation("androidx.xr.scenecore:scenecore:1.0.1")
    implementation("androidx.xr.runtime:runtime:1.0.0")
    // Following the real puck: the head's pose, and the film's ArUco markers in the camera
    implementation("androidx.xr.arcore:arcore:1.0.0")
    implementation("org.opencv:opencv:4.12.0")
    implementation("androidx.activity:activity-ktx:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.4")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    testImplementation("junit:junit:4.13.2")
}
