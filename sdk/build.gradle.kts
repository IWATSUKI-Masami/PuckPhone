plugins {
    id("com.android.library")
    `maven-publish`
}

group = "jp.smdlab.puckphone"
version = "0.2.1"

android {
    namespace = "jp.smdlab.puckphone.sdk"
    compileSdk = 36
    defaultConfig { minSdk = 34 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    publishing { singleVariant("release") { withSourcesJar() } }
}

publishing {
    publications {
        register<MavenPublication>("release") {
            artifactId = "sdk"
            afterEvaluate { from(components["release"]) }
        }
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}
