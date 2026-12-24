import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

val localProperties = Properties()
val localPropertiesFile = rootProject.file("local.properties")
if (localPropertiesFile.exists()) {
    localPropertiesFile.inputStream().use { localProperties.load(it) }
}

fun localProperty(name: String): String =
    localProperties.getProperty(name)?.trim() ?: ""

fun configValue(name: String, envName: String? = null): String {
    val fromLocal = localProperty(name)
    if (fromLocal.isNotBlank()) return fromLocal
    if (envName != null) return System.getenv(envName)?.trim() ?: ""
    return ""
}

fun buildConfigString(value: String): String {
    val escaped = value.replace("\\", "\\\\").replace("\"", "\\\"")
    return "\"$escaped\""
}

android {
    namespace = "com.specktest.chat"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.specktest.chat"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        buildConfigField("String", "MODEL_BASE_URL", buildConfigString(configValue("MODEL_BASE_URL")))
        buildConfigField("String", "MODEL_NAME", buildConfigString(configValue("MODEL_NAME")))
        buildConfigField("String", "MODEL_API_KEY", buildConfigString(configValue("MODEL_API_KEY", "OPENROUTER_API_KEY")))
        buildConfigField("String", "MODEL_CONTEXT_WINDOW", buildConfigString(configValue("MODEL_CONTEXT_WINDOW", "MODEL_CONTEXT_WINDOW")))
        val searchApiKey = localProperty("SEARCH_API_KEY")
            .ifBlank { localProperty("TAVILY_API_KEY") }
            .ifBlank { System.getenv("SEARCH_API_KEY")?.trim() ?: "" }
            .ifBlank { System.getenv("TAVILY_API_KEY")?.trim() ?: "" }
        buildConfigField("String", "SEARCH_API_BASE_URL", buildConfigString(configValue("SEARCH_API_BASE_URL", "SEARCH_API_BASE_URL")))
        buildConfigField("String", "SEARCH_API_KEY", buildConfigString(searchApiKey))
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    sourceSets {
        getByName("androidTest").assets.srcDir("$projectDir/schemas")
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.retrofit)
    implementation(libs.okhttp)
    implementation(libs.androidx.datastore.preferences)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)

    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.core.ktx)
    androidTestImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.androidx.room.testing)

    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
