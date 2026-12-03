plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.compose.compiler)
    alias(libs.plugins.compose.multiplatform)
}

kotlin {
    // Pin the toolchain like :shared and :desktopApp — otherwise
    // compileDebugJavaWithJavac inherits Gradle's own JVM, which may be a JRE.
    jvmToolchain(17)

    androidTarget()

    sourceSets {
        val androidMain by getting {
            dependencies {
                implementation(project(":shared"))
                implementation(compose.material3)
                implementation(libs.androidx.activity.compose)
            }
        }
    }
}

android {
    namespace = "com.avicennasis.bluepaper"
    // androidx.core 1.19.0 (forced below for the security bump in 62e2db5)
    // requires callers to compile against API 37+, and Compose 1.13.0's
    // androidx.compose artifacts require 37.1+ (AAR metadata check), so we
    // compile against 37.2. targetSdk stays at 36 deliberately — that is a
    // runtime-behaviour choice, not a build one.
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "com.avicennasis.bluepaper"
        minSdk = 26
        targetSdk = 36
        versionCode = 2
        versionName = "0.9.0"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

configurations.all {
    resolutionStrategy {
        force("androidx.core:core:1.19.1")
        force("androidx.core:core-ktx:1.19.1")
        force(
            "io.netty:netty-codec-http2:4.2.21.Final",
            "io.netty:netty-codec-http:4.2.21.Final",
            "io.netty:netty-codec:4.2.21.Final",
            "io.netty:netty-common:4.2.21.Final",
            "io.netty:netty-handler:4.2.21.Final",
            "io.netty:netty-handler-proxy:4.2.21.Final",
            "com.google.protobuf:protobuf-java:4.36.2",
            "org.bouncycastle:bcprov-jdk18on:1.87",
            "org.bouncycastle:bcpkix-jdk18on:1.87",
            "org.bitbucket.b_c:jose4j:0.9.7",
            "org.jdom:jdom2:2.0.6.1",
            "commons-io:commons-io:2.22.0",
        )
    }
}
