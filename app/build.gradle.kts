import java.util.Properties
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("com.google.devtools.ksp")
    id("com.google.dagger.hilt.android")
}
val localProps = Properties().apply { val f = rootProject.file("local.properties"); if (f.exists()) f.inputStream().use { load(it) } }
fun lp(k: String) = (localProps.getProperty(k) ?: "").replace("\"", "")
android {
    namespace = "com.arabsubs.app"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.arabsubs.app"
        minSdk = 26
        targetSdk = 34
        versionCode = 12
        versionName = "12"
        // Optional personal build: keys come from local.properties (never committed). Empty in the repo.
        buildConfigField("String", "DEF_SUBDL", "\"" + lp("key.subdl") + "\"")
        buildConfigField("String", "DEF_OPENSUBTITLES", "\"" + lp("key.opensubtitles") + "\"")
        buildConfigField("String", "DEF_SUBSOURCE", "\"" + lp("key.subsource") + "\"")
        buildConfigField("String", "DEF_WYZIE", "\"" + lp("key.wyzie") + "\"")
        buildConfigField("String", "DEF_GEMINI", "\"" + lp("key.gemini") + "\"")
    }
    buildTypes {
        release { isMinifyEnabled = false }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
    composeOptions { kotlinCompilerExtensionVersion = "1.5.14" }
    testOptions { unitTests { isIncludeAndroidResources = true } }
    packaging { resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "META-INF/DEPENDENCIES", "META-INF/INDEX.LIST") }
}
dependencies {
    implementation(project(":core"))
    implementation(platform("androidx.compose:compose-bom:2024.06.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation("io.coil-kt:coil-compose:2.6.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.2")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.2")
    implementation("androidx.hilt:hilt-navigation-compose:1.2.0")
    implementation("com.google.dagger:hilt-android:2.51.1")
    ksp("com.google.dagger:hilt-android-compiler:2.51.1")
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")
    implementation("androidx.core:core-ktx:1.13.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.12.2")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
