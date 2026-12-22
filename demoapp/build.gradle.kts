plugins { id("com.android.application") }

android {
    namespace = "jp.smdlab.puckphone.demo"
    compileSdk = 36
    defaultConfig {
        applicationId = "jp.smdlab.puckphone.demo"
        minSdk = 34
        targetSdk = 34
        versionCode = 1
        versionName = "0.1-spike"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":sdk"))
    testImplementation("junit:junit:4.13.2")
}
