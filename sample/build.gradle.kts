plugins { id("com.android.application") }

android {
    namespace = "jp.smdlab.puckphone.sample"
    compileSdk = 36
    defaultConfig {
        applicationId = "jp.smdlab.puckphone.sample"
        minSdk = 34
        targetSdk = 34
        versionCode = 3
        versionName = "0.2.1"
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
