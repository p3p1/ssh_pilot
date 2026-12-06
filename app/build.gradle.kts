plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "app.sshpilot"
    compileSdk = 37

    defaultConfig {
        applicationId = "app.sshpilot"
        minSdk = 33          // Ed25519 nel provider di sistema + chiavi Keystore con finestra di autenticazione
        targetSdk = 36
        versionCode = 3
        versionName = "0.1.0"
    }

    signingConfigs {
        // Chiave fissa: ogni build si installa sopra la precedente senza perdere i dati (chiave SSH).
        getByName("debug") {
            storeFile = file("sshpilot.keystore")
            storePassword = "sshpilot"
            keyAlias = "sshpilot"
            keyPassword = "sshpilot"
        }
    }

    buildFeatures { compose = true }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "/META-INF/INDEX.LIST"
            excludes += "/META-INF/io.netty.versions.properties"
            excludes += "/META-INF/{DEPENDENCIES,LICENSE,LICENSE.txt,NOTICE,NOTICE.txt,*.kotlin_module}"
            excludes += "/META-INF/versions/**"
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.10.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material3:material3-window-size-class")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation("androidx.fragment:fragment-ktx:1.8.9")
    implementation("androidx.biometric:biometric:1.1.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    implementation("org.connectbot.sshlib:sshlib:0.5.0")   // client SSH
    implementation("org.connectbot:termlib:0.4.0")          // terminale Compose

    implementation("com.github.android-password-store:kage:0.1.0")                 // age
    implementation("org.eclipse.jgit:org.eclipse.jgit:5.13.3.202401111512-r")     // git (ultima serie compatibile con Android)
}
