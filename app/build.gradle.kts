plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

android {
    namespace = "dev.neki"
    compileSdk = 35
    defaultConfig {
        applicationId = "dev.neki"
        minSdk = 26
        targetSdk = 35
        versionCode = 104
        versionName = "2.5.13"
        testInstrumentationRunner = "dev.neki.test.KeyboardCheck"
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // Sideloadable performance build. Never use the development key for store distribution.
            signingConfig = signingConfigs.getByName("debug")
        }
        create("online") {
            initWith(getByName("release"))
            matchingFallbacks += "release"
        }
        create("arm64") {
            initWith(getByName("online"))
            matchingFallbacks += "release"
            ndk.abiFilters.add("arm64-v8a")
        }
    }
    sourceSets.getByName("arm64").setRoot("src/online")
    // Only the opt-in network variant compiles the ML Kit provider.
    listOf("debug","release").forEach {
        sourceSets.getByName(it).java.srcDir("src/offline/java")
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    for (variant in listOf("online","arm64")) add(variant+"Implementation","com.google.mlkit:translate:17.0.3")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("androidx.documentfile:documentfile:1.0.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    implementation("androidx.compose.animation:animation")
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.7")
    implementation("androidx.savedstate:savedstate-ktx:1.2.1")
    implementation("androidx.datastore:datastore-preferences:1.1.2")
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")
    implementation("androidx.exifinterface:exifinterface:1.3.7")
    implementation("com.materialkolor:material-color-utilities:1.7.1")
}
