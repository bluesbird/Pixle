plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "org.bluesbird.pixle"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "org.bluesbird.pixle"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
        // The web client's ID, which the API checks ID tokens for. It is public.
        buildConfigField(
            "String", "GOOGLE_CLIENT_ID",
            "\"313809820622-dsc9ql4jer4u3tvi7fl36rid8aq1tlfj.apps.googleusercontent.com\"",
        )
    }

    buildTypes {
        debug {
            buildConfigField("String", "BASE_URL", "\"http://localhost:5173\"")
        }
        release {
            buildConfigField("String", "BASE_URL", "\"https://pixle.duckdns.org\"")
        }
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.activity.compose)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.ktor)
    implementation(libs.compose.material3)
    implementation(libs.credentials)
    implementation(libs.credentials.play.services.auth)
    implementation(libs.datastore.preferences)
    implementation(libs.googleid)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.navigation.compose)
    implementation(libs.serialization.json)
    implementation(libs.work.runtime)

    testImplementation(libs.coroutines.test)
    testImplementation(libs.junit)
    testImplementation(libs.ktor.client.mock)
}
