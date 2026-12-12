// Yapı Jetchat (android/compose-samples) app/build.gradle.kts dosyasından uyarlanmıştır (Apache-2.0).
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.gencode.app"
    compileSdk {
        version = release(libs.versions.compileSdk.get().toInt()) {
            minorApiLevel = libs.versions.compileSdkMinor.get().toInt()
        }
    }

    defaultConfig {
        applicationId = "com.gencode.app"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        // CI'da her derleme bir öncekinden büyük olsun (aynı imzayla üzerine kurulurken sürüm düşürme hatası çıkmasın).
        versionCode = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // GitHub'a cihaz kodu ile giriş için OAuth uygulamasının Client ID'si (gizli değildir). Verilmezse uygulama
        // ilk girişte kullanıcıdan ister. Ver: -Pgencode.githubClientId=Ov23li... ya da GENCODE_GITHUB_CLIENT_ID ortam değişkeni.
        val githubClientId = providers.gradleProperty("gencode.githubClientId")
            .orElse(providers.environmentVariable("GENCODE_GITHUB_CLIENT_ID"))
            .getOrElse("")
            .filter { it.isLetterOrDigit() || it == '.' || it == '_' || it == '-' }
        buildConfigField("String", "GITHUB_CLIENT_ID", "\"$githubClientId\"")
    }

    // Debug imzası: AGP'nin makineye özel varsayılan debug anahtarı (~/.android/debug.keystore).
    // Repoda sabit, herkese açık bir debug anahtarı TUTULMAZ: onunla imzalı APK'yı günlük kullanan birine aynı
    // anahtarla imzalanmış zararlı bir APK güncelleme olarak kurulabilir. Günlük kullanım için gizli anahtarla
    // imzalı release APK'sı kullanılır (bkz. .github/workflows/android.yml).

    // Release imzası: keystore ve şifreler yalnızca ortam değişkenlerinden okunur, repoda tutulmaz.
    // CI bunları repo secret'larından geçici bir dosyaya çözer (bkz. .github/workflows/android.yml).
    // GENCODE_KEYSTORE_FILE tanımlı değilse (ör. fork PR'ı ya da yerel derleme) release imzasız derlenir.
    val releaseKeystore = providers.environmentVariable("GENCODE_KEYSTORE_FILE").orNull
        ?.takeIf { it.isNotBlank() }
        ?.let { file(it) }
        ?.takeIf { it.isFile }
    val releaseSigning = releaseKeystore?.let { storeFile ->
        signingConfigs.create("release") {
            this.storeFile = storeFile
            storePassword = providers.environmentVariable("GENCODE_KEYSTORE_PASSWORD").orNull
            keyAlias = providers.environmentVariable("GENCODE_KEY_ALIAS").orNull
            // keytool PKCS12 deposunda anahtar şifresi depo şifresiyle aynıdır; ayrıca verilmezse onu kullan.
            keyPassword = providers.environmentVariable("GENCODE_KEY_PASSWORD").orNull?.takeIf { it.isNotEmpty() }
                ?: storePassword
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            // R8: kod küçültme + karartma. Kurallar proguard-rules.pro'da; yeni bir kütüphane eklenince release'i sına.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            releaseSigning?.let { signingConfig = it }
        }
    }

    kotlin {
        compilerOptions {
            jvmTarget = JvmTarget.fromTarget("17")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging.resources {
        // Ktor, OkHttp ve diğer kütüphaneler aynı META-INF dosyalarını getirir.
        excludes += "/META-INF/{AL2.0,LGPL2.1}"
        excludes += "/META-INF/INDEX.LIST"
        excludes += "/META-INF/DEPENDENCIES"
        excludes += "/META-INF/io.netty.versions.properties"
    }
}

dependencies {
    val composeBom = platform(libs.androidx.compose.bom)
    implementation(composeBom)

    // AndroidX / Compose
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.datastore.preferences)

    // Kotlin
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    // Ktor server (SUNUCU modu)
    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.cio)
    implementation(libs.ktor.server.auth)
    implementation(libs.ktor.server.content.negotiation)
    implementation(libs.ktor.server.websockets)
    implementation(libs.ktor.serialization.kotlinx.json)

    // Ktor client (KUMANDA modu)
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.cio)
    implementation(libs.ktor.client.content.negotiation)

    // OkHttp + SSE
    implementation(libs.okhttp)
    implementation(libs.okhttp.sse)

    // Markdown (Sohbet ekranı)
    implementation(libs.markdown.renderer)
    implementation(libs.markdown.renderer.m3)
    implementation(libs.markdown.renderer.code)

    // Sürükle-bırak (Modeller ekranı)
    implementation(libs.reorderable)

    // Cam efekti (Haze)
    implementation(libs.haze)
    implementation(libs.haze.blur)

    // QR
    implementation(libs.zxing.core)
    implementation(libs.zxing.android.embedded)

    testImplementation(libs.junit)
    testImplementation(libs.ktor.server.test.host)
    testImplementation(libs.ktor.client.mock)
}
