plugins {
    id("com.android.application") version "9.2.1"
}

android {
    namespace = "io.github.hanenashi.tracerr"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.hanenashi.tracerr"
        minSdk = 28
        targetSdk = 36
        versionCode = 10
        versionName = "0.6.0-rc.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
}

dependencies {
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
}
