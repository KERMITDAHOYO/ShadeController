plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val nanoSketch = providers.fileContents(
    rootProject.layout.projectDirectory.file("arduino/Solar_Shade_Controller/Solar_Shade_Controller.ino")
).asText.get()

fun nanoString(name: String): String =
    requireNotNull(Regex("""\b${Regex.escape(name)}\[\]\s*=\s*("[^"\\\r\n]*")""").find(nanoSketch)) {
        "Expected a plain string literal for $name in the Nano firmware"
    }.groupValues[1]

android {
    namespace = "com.example.solarshadecontroller"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.example.solarshadecontroller"
        minSdk = 26
        targetSdk = 37
        versionCode = 4
        versionName = "3.2"
        buildConfigField("String", "NANO_SSID", nanoString("kApName"))
        buildConfigField("String", "NANO_PASSWORD", nanoString("kApPassword"))
        buildConfigField("String", "NANO_API_TOKEN", nanoString("kApiToken"))

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    sourceSets.getByName("test").resources.directories.add(rootProject.file("arduino/tests/fixtures").absolutePath)
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.compose.material.icons.extended)
    testImplementation(libs.junit)
    // Android supplies org.json at runtime; this gives the protocol parser a real JVM test implementation.
    testImplementation(libs.json.jvm.test)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
