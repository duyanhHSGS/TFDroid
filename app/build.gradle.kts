plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "chad.tfdroid"
    compileSdk = 36

    defaultConfig {
        applicationId = "chad.tfdroid"
        minSdk = 30
        targetSdk = 36
        versionCode = 2
        versionName = "0.1.1-dev"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    packaging {
        resources.excludes.add("META-INF/INDEX.LIST")
    }
    sourceSets["main"].jniLibs.srcDir(rootProject.file("native/grox/build/jni"))
    buildFeatures {
        compose = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation("io.modelcontextprotocol:kotlin-sdk-server:0.14.0")
    implementation("io.ktor:ktor-server-cio:3.4.3")
    implementation("androidx.activity:activity-compose:1.8.0")
    implementation(platform("androidx.compose:compose-bom:2024.09.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
}
