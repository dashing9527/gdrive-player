import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val localProps = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) {
        file.inputStream().use { load(it) }
    }
}

// Configure your own Android OAuth Client ID via local.properties (OAUTH_CLIENT_ID=...)
// or Gradle property (-POAUTH_CLIENT_ID=...). Pass -PPUBLIC_RELEASE=true to force an empty
// Client ID for public Release builds without touching local.properties.
val defaultBuiltInClientId = ""

val isPublicRelease = (project.findProperty("PUBLIC_RELEASE") as String?)
    ?.equals("true", ignoreCase = true) == true

val oauthClientId = when {
    isPublicRelease -> ""
    project.hasProperty("OAUTH_CLIENT_ID") ->
        (project.findProperty("OAUTH_CLIENT_ID") as String?)?.trim().orEmpty()
    else ->
        localProps.getProperty("OAUTH_CLIENT_ID")?.trim()?.takeIf { it.isNotEmpty() }
            ?: defaultBuiltInClientId
}

fun resolveSigningParam(name: String): String? =
    (project.findProperty(name) as String?)?.trim()?.takeIf { it.isNotEmpty() }
        ?: System.getenv(name)?.trim()?.takeIf { it.isNotEmpty() }

val releaseStoreFilePath = resolveSigningParam("RELEASE_STORE_FILE")
val releaseStorePassword = resolveSigningParam("RELEASE_STORE_PASSWORD")
val releaseKeyAlias = resolveSigningParam("RELEASE_KEY_ALIAS")
val releaseKeyPassword = resolveSigningParam("RELEASE_KEY_PASSWORD")
val anyReleaseSigningProvided = listOf(
    releaseStoreFilePath,
    releaseStorePassword,
    releaseKeyAlias,
    releaseKeyPassword
).any { !it.isNullOrEmpty() }
val hasReleaseSigning = !releaseStoreFilePath.isNullOrEmpty() &&
    !releaseStorePassword.isNullOrEmpty() &&
    !releaseKeyAlias.isNullOrEmpty() &&
    !releaseKeyPassword.isNullOrEmpty() &&
    file(releaseStoreFilePath).exists()
if (anyReleaseSigningProvided && !hasReleaseSigning) {
    logger.warn(
        "Incomplete or invalid RELEASE_STORE_* signing parameters (storeFile=$releaseStoreFilePath); release APK will be built unsigned."
    )
}

val oauthRedirectScheme = if (oauthClientId.endsWith(".apps.googleusercontent.com")) {
    val prefix = oauthClientId.removeSuffix(".apps.googleusercontent.com")
    "com.googleusercontent.apps.$prefix"
} else {
    "com.jackma.driveplayer"
}

val escapedClientId = oauthClientId
    .replace("\\", "\\\\")
    .replace("\"", "\\\"")

android {
    namespace = "com.jackma.driveplayer"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.jackma.driveplayer"
        minSdk = 26
        targetSdk = 34
        versionCode = 8
        versionName = "1.5.1"

        manifestPlaceholders["oauthRedirectScheme"] = oauthRedirectScheme
        buildConfigField("String", "DEFAULT_OAUTH_CLIENT_ID", "\"$escapedClientId\"")
        buildConfigField("String", "OAUTH_REDIRECT_URI", "\"$oauthRedirectScheme:/oauth2redirect\"")
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(releaseStoreFilePath!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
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
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.10.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.navigation:navigation-compose:2.8.4")
    implementation("androidx.browser:browser:1.8.0")

    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-ui:1.4.1")
    implementation("androidx.media3:media3-datasource-okhttp:1.4.1")
    implementation("androidx.media3:media3-session:1.4.1")

    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    testImplementation("junit:junit:4.13.2")
}
