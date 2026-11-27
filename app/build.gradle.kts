import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
android {
    namespace = "app.snaplauncher"
    compileSdk = 36
    defaultConfig {
        applicationId = "app.snaplauncher"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "1.1"
        // Private values come from config.properties (git-ignored); see config.properties.example.
        val cfg = Properties().apply {
            // -PconfigFile=/path/to/other.properties swaps the file (used to build clean README screenshots).
            val name = providers.gradleProperty("configFile").getOrElse("config.properties")
            rootProject.file(name).takeIf { it.exists() }?.reader()?.use { load(it) }
        }
        buildConfigField("String", "TMDB_KEY", "\"${cfg.getProperty("tmdb.key", "").trim()}\"")
        buildConfigField("String", "PLEX_URL", "\"${cfg.getProperty("plex.url", "").trim().trimEnd('/')}\"")
        // demo=true builds show fixture data (network, Bluetooth devices, default shelf) so screenshots hold nothing personal.
        buildConfigField("boolean", "DEMO", cfg.getProperty("demo", "false").trim().toBoolean().toString())
        buildConfigField("String", "ONLY_PACKAGES", "\"${cfg.getProperty("only.packages", "").replace("\\s".toRegex(), "")}\"")
    }
    buildTypes { release { isMinifyEnabled = false; signingConfig = signingConfigs.getByName("debug") } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
}
dependencies {
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.ui:ui:1.8.2")
    implementation("androidx.compose.foundation:foundation:1.8.2")
    implementation("androidx.compose.animation:animation:1.8.2")
}
