plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.android.library)
}

kotlin {
    // Pin the toolchain (as desktopApp does) so the JVM compile tasks don't
    // inherit whatever JVM runs Gradle — on a box whose default `java` is a
    // JRE (no javac), compileDesktopMainJava fails with "does not provide the
    // required capabilities: [JAVA_COMPILER]". JDK 17 matches README and CI.
    jvmToolchain(17)

    androidTarget()

    jvm("desktop")

    listOf(
        iosArm64(),
        iosSimulatorArm64(),
    ).forEach { target ->
        target.binaries.framework {
            baseName = "shared"
        }
    }

    sourceSets {
        val commonMain by getting {
            dependencies {
                implementation(compose.runtime)
                implementation(compose.foundation)
                implementation(compose.material3)
                implementation(libs.kotlinx.coroutines.core)
                implementation(libs.kotlinx.serialization.json)
                implementation(libs.kable.core)
            }
        }

        val commonTest by getting {
            dependencies {
                implementation(kotlin("test"))
                implementation(libs.kotlinx.coroutines.test)
            }
        }

        val androidMain by getting {
            dependencies {
                implementation("com.google.zxing:core:3.5.4")
                implementation(libs.androidx.activity.compose)
                implementation(libs.androidx.core.ktx)
            }
        }

        val desktopMain by getting {
            dependencies {
                implementation(compose.desktop.currentOs)
                implementation("com.google.zxing:core:3.5.4")
                implementation(libs.dbus.java.core)
                implementation(libs.dbus.java.transport.jnr.unixsocket)
                implementation(libs.jserialcomm)
                runtimeOnly(libs.slf4j.simple)
            }
        }

        val iosArm64Main by getting
        val iosSimulatorArm64Main by getting
        val iosMain by creating {
            dependsOn(commonMain)
            iosArm64Main.dependsOn(this)
            iosSimulatorArm64Main.dependsOn(this)
        }
    }
}

android {
    namespace = "com.avicennasis.bluepaper.shared"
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
        minSdk = 26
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
    }
}
