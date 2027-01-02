plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

// Export versioned Room database schemas into the source-controlled schema directory.
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

// Room 2.8.5 schema-bundle serializers require kotlinx.serialization 1.8.1+.
// Keep the isolated KSP processor classpath aligned with Room's published runtime
// instead of allowing an older transitive serializer API to win resolution.
val roomSchemaSerializationVersion = "1.8.1"
configurations.matching { it.name.startsWith("ksp") }.configureEach {
    resolutionStrategy.force(
        "org.jetbrains.kotlinx:kotlinx-serialization-core:$roomSchemaSerializationVersion",
        "org.jetbrains.kotlinx:kotlinx-serialization-core-jvm:$roomSchemaSerializationVersion",
        "org.jetbrains.kotlinx:kotlinx-serialization-json:$roomSchemaSerializationVersion",
        "org.jetbrains.kotlinx:kotlinx-serialization-json-jvm:$roomSchemaSerializationVersion"
    )
}

// Supabase publishable keys are intended for client-side use. Never pass a
// Supabase secret/service-role key through these BuildConfig fields.
fun String.asBuildConfigLiteral(): String {
    val escaped = replace("\\", "\\\\")
        .replace("\"", "\\\"")
        .replace("\n", "\\n")
        .replace("\r", "\\r")
    return "\"$escaped\""
}

val supabaseUrlForBuild = providers.environmentVariable("SUPABASE_URL")
    .orElse(providers.gradleProperty("SUPABASE_URL"))
    .getOrElse("")
val supabasePublishableKeyForBuild = providers.environmentVariable("SUPABASE_ANON_KEY")
    .orElse(providers.gradleProperty("SUPABASE_ANON_KEY"))
    .getOrElse("")

// Public verification configuration only. Empty defaults keep signed OTA patching disabled.
val timetablePatchManifestUrlForBuild = providers.environmentVariable("FYTT_TIMETABLE_PATCH_MANIFEST_URL")
    .orElse(providers.gradleProperty("FYTT_TIMETABLE_PATCH_MANIFEST_URL"))
    .getOrElse("")
val timetablePatchRsaPublicKeyForBuild = providers.environmentVariable("FYTT_TIMETABLE_PATCH_RSA_PUBLIC_KEY")
    .orElse(providers.gradleProperty("FYTT_TIMETABLE_PATCH_RSA_PUBLIC_KEY"))
    .getOrElse("")

// Optional unknown-train enrichment is entirely disabled unless both values are configured.
// This API key is a public-client token, not a server secret; never place privileged credentials here.
val unknownTrainEnrichmentEndpointForBuild = providers.environmentVariable("FYTT_UNKNOWN_TRAIN_ENRICHMENT_ENDPOINT")
    .orElse(providers.gradleProperty("FYTT_UNKNOWN_TRAIN_ENRICHMENT_ENDPOINT"))
    .getOrElse("")
val unknownTrainEnrichmentApiKeyForBuild = providers.environmentVariable("FYTT_UNKNOWN_TRAIN_ENRICHMENT_API_KEY")
    .orElse(providers.gradleProperty("FYTT_UNKNOWN_TRAIN_ENRICHMENT_API_KEY"))
    .getOrElse("")

// CI decodes KEYSTORE_BASE64 into KEYSTORE_PATH. Release APK/AAB tasks fail
// closed unless the keystore, store password, key alias and key password are present.
val releaseKeystorePath = providers.environmentVariable("KEYSTORE_PATH").orNull
val releaseKeystoreFile = releaseKeystorePath
    ?.takeIf { it.isNotBlank() }
    ?.let { file(it) }
val releaseStorePassword = providers.environmentVariable("KEYSTORE_PASSWORD").orNull
val releaseKeyAlias = providers.environmentVariable("KEY_ALIAS").orNull
val releaseKeyPassword = providers.environmentVariable("KEY_PASSWORD").orNull
val hasReleaseSigning = releaseKeystoreFile?.isFile == true &&
    !releaseStorePassword.isNullOrBlank() &&
    !releaseKeyAlias.isNullOrBlank() &&
    !releaseKeyPassword.isNullOrBlank()

// Never let release tasks silently emit an unsigned artifact. Debug and unit-test
// tasks remain available without release credentials.
val releaseArtifactRequested = gradle.startParameter.taskNames.any { taskName ->
    taskName.substringAfterLast(":").lowercase() in setOf("assemblerelease", "bundlerelease")
}
if (releaseArtifactRequested && !hasReleaseSigning) {
    throw org.gradle.api.GradleException(
        "Release APK/AAB signing is required. Configure KEYSTORE_PATH, KEYSTORE_PASSWORD, KEY_ALIAS, and KEY_PASSWORD."
    )
}

android {
    namespace = "com.findyourtrain.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.findyourtrain.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 2
        versionName = "1.0.1"

        // Values are blank for local/offline builds unless supplied at build time.
        buildConfigField("String", "SUPABASE_URL", supabaseUrlForBuild.asBuildConfigLiteral())
        buildConfigField("String", "SUPABASE_ANON_KEY", supabasePublishableKeyForBuild.asBuildConfigLiteral())
        buildConfigField("String", "TIMETABLE_PATCH_MANIFEST_URL", timetablePatchManifestUrlForBuild.asBuildConfigLiteral())
        buildConfigField("String", "TIMETABLE_PATCH_RSA_PUBLIC_KEY", timetablePatchRsaPublicKeyForBuild.asBuildConfigLiteral())
        buildConfigField("String", "UNKNOWN_TRAIN_ENRICHMENT_ENDPOINT", unknownTrainEnrichmentEndpointForBuild.asBuildConfigLiteral())
        buildConfigField("String", "UNKNOWN_TRAIN_ENRICHMENT_API_KEY", unknownTrainEnrichmentApiKeyForBuild.asBuildConfigLiteral())

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = releaseKeystoreFile!!
                storePassword = releaseStorePassword!!
                keyAlias = releaseKeyAlias!!
                keyPassword = releaseKeyPassword!!
            }
        }
    }

    buildTypes {
        release {
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            isMinifyEnabled = true
            isShrinkResources = true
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

    // rail_corridor.bin uses fixed offsets so Android can seek directly to nearby tiles.
    androidResources {
        noCompress += "bin"
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    // Core Android & Lifecycle
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.browser:browser:1.8.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.activity:activity-compose:1.9.3")

    // Jetpack Compose BOM + Material 3 + Icons
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    androidTestImplementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.navigation:navigation-compose:2.8.5")

    // Room + SQLite FTS5 support + Coroutines
    val roomVersion = "2.8.5"
    implementation("androidx.room:room-runtime:$roomVersion")
    implementation("androidx.room:room-ktx:$roomVersion")
    ksp("androidx.room:room-compiler:$roomVersion")
    implementation("androidx.sqlite:sqlite-bundled:2.7.1")

    // Coroutines
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // WorkManager for 3-hour pre-departure PNR reminders
    implementation("androidx.work:work-runtime-ktx:2.10.0")

    // Testing
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:core-ktx:1.6.1")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
