import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val keystoreProperties = Properties()
val keystorePropertiesFile = rootProject.file("keystore.properties")
if (keystorePropertiesFile.exists()) {
    keystorePropertiesFile.inputStream().use { keystoreProperties.load(it) }
}

// Публичные параметры Supabase Auth берутся из local.properties (не коммитится).
// Publishable/anon key — публичный клиентский ключ; service_role в приложение не попадает.
val localProperties = Properties()
val localPropertiesFile = rootProject.file("local.properties")
if (localPropertiesFile.exists()) {
    localPropertiesFile.inputStream().use { localProperties.load(it) }
}
val supabaseUrl = localProperties.getProperty("SUPABASE_URL", "").trim()
val supabasePublishableKey = localProperties.getProperty("SUPABASE_PUBLISHABLE_KEY", "").trim()
    .ifBlank { localProperties.getProperty("SUPABASE_ANON_KEY", "").trim() }

// Учётные данные OAuth-приложений часов (выдаются производителями после регистрации)
// читаются из watch.properties (не коммитится), чтобы секреты не попадали в исходники.
val watchProperties = Properties()
val watchPropertiesFile = rootProject.file("watch.properties")
if (watchPropertiesFile.exists()) {
    watchPropertiesFile.inputStream().use { watchProperties.load(it) }
}

fun quoted(value: String): String = "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

android {
    namespace = "com.startline.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.startline.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 110
        versionName = "1.0.10"
        resourceConfigurations += listOf("ru")

        buildConfigField("String", "SUPABASE_URL", quoted(supabaseUrl))
        buildConfigField("String", "SUPABASE_PUBLISHABLE_KEY", quoted(supabasePublishableKey))

        buildConfigField("String", "WATCH_AMAZFIT_CLIENT_ID", quoted(watchProperties.getProperty("amazfit.clientId", "")))
        buildConfigField("String", "WATCH_AMAZFIT_CLIENT_SECRET", quoted(watchProperties.getProperty("amazfit.clientSecret", "")))
        buildConfigField("String", "WATCH_GARMIN_CLIENT_ID", quoted(watchProperties.getProperty("garmin.clientId", "")))
        buildConfigField("String", "WATCH_GARMIN_CLIENT_SECRET", quoted(watchProperties.getProperty("garmin.clientSecret", "")))
        buildConfigField("String", "WATCH_HUAWEI_CLIENT_ID", quoted(watchProperties.getProperty("huawei.clientId", "")))
        buildConfigField("String", "WATCH_HUAWEI_CLIENT_SECRET", quoted(watchProperties.getProperty("huawei.clientSecret", "")))
        buildConfigField("String", "WATCH_POLAR_CLIENT_ID", quoted(watchProperties.getProperty("polar.clientId", "")))
        buildConfigField("String", "WATCH_POLAR_CLIENT_SECRET", quoted(watchProperties.getProperty("polar.clientSecret", "")))
    }

    signingConfigs {
        if (keystorePropertiesFile.exists()) {
            create("release") {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (keystorePropertiesFile.exists()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
        freeCompilerArgs = listOf("-Xskip-prerelease-check")
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.6")

    implementation("androidx.compose.ui:ui:1.7.3")
    implementation("androidx.compose.ui:ui-graphics:1.7.3")
    implementation("androidx.compose.ui:ui-tooling-preview:1.7.3")
    implementation("androidx.compose.foundation:foundation:1.7.3")
    implementation("androidx.compose.material3:material3:1.3.0")
    implementation("androidx.compose.material:material-icons-extended:1.7.3")

    // Сетевой слой: единый OkHttpClient (пул соединений HTTP/2, gzip, таймауты, отмена вызовов).
    implementation("com.squareup.okhttp3:okhttp:4.12.1")
    // Фоновая периодическая синхронизация (WorkManager).
    implementation("androidx.work:work-runtime-ktx:2.12.0")
    // Supabase Auth (тот же стек, что в online-challenges; версии уже есть в локальном кэше Gradle).
    val supabaseVersion = "3.0.3"
    implementation("io.github.jan-tennert.supabase:auth-kt:$supabaseVersion")
    implementation("io.ktor:ktor-client-okhttp:3.0.2")

    debugImplementation("androidx.compose.ui:ui-tooling:1.7.3")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20231013")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.1")
    testImplementation("com.squareup.okhttp3:okhttp-tls:4.12.1")
}
