import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// Build-time values, never committed: android/local.properties or .env on a PC, environment variables in CI.
val local = Properties().apply {
    for (path in listOf("../.env", "local.properties")) {
        val f = rootProject.file(path)
        if (f.exists()) f.reader().use { load(it) }
    }
}

fun secret(name: String, default: String = ""): String =
    (System.getenv(name)?.takeIf { it.isNotBlank() } ?: local.getProperty(name)?.takeIf { it.isNotBlank() } ?: default).trim()

fun quoted(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

android {
    namespace = "gr.hypertransit.app"
    compileSdk { version = release(37) { minorApiLevel = 2 } }

    defaultConfig {
        applicationId = "gr.hypertransit.app"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"
        // Real phones are arm64; x86_64 is for emulators.
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }

        buildConfigField("String", "BACKEND_URL", quoted(secret("BACKEND_URL", "http://10.0.2.2:3000").trimEnd('/')))
        // OAuth client of type "Web application": the audience of the ID token the backend checks.
        buildConfigField("String", "GOOGLE_WEB_CLIENT_ID", quoted(secret("GOOGLE_WEB_CLIENT_ID")))
        // The Mapbox SDK reads this resource by name.
        resValue("string", "mapbox_access_token", secret("MAPBOX_PUBLIC_TOKEN", "unset"))
    }

    // One fixed key for every build (scripts/android-signing.sh), so updates install over each
    // other and Google sign-in keeps recognising the app. Without it the per-machine debug key is used.
    val keystore = rootProject.file("keystore/hypertransit.jks")
    if (keystore.exists() && secret("ANDROID_KEYSTORE_PASSWORD").isNotEmpty()) {
        signingConfigs.create("app") {
            storeFile = keystore
            storePassword = secret("ANDROID_KEYSTORE_PASSWORD")
            keyAlias = "hypertransit"
            keyPassword = secret("ANDROID_KEYSTORE_PASSWORD")
        }
    }

    buildTypes {
        val key = signingConfigs.findByName("app") ?: signingConfigs.getByName("debug")
        debug {
            signingConfig = key
            buildConfigField("boolean", "LAUNCH_ARGS", "true")
        }
        release {
            signingConfig = key
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            buildConfigField("boolean", "LAUNCH_ARGS", "false")
        }
        // The release build, but able to open a given screen on a local backend: for CI screenshots.
        create("screens") {
            initWith(getByName("release"))
            buildConfigField("boolean", "LAUNCH_ARGS", "true")
        }
    }

    // Made-up live notifications for the builds that can open them, and for the tests.
    for (name in listOf("debug", "screens")) sourceSets.getByName(name) {
        kotlin.directories.add("src/samples/kotlin")
        resources.directories.add("src/samples/resources")
    }
    sourceSets.getByName("screens") {
        manifest.srcFile("src/debug/AndroidManifest.xml")
        res.directories.add("src/debug/res")
    }

    buildFeatures {
        compose = true
        buildConfig = true
        resValues = true
    }

    androidResources { generateLocaleConfig = true }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        abortOnError = true
        warningsAsErrors = false
        // Versions are pinned on purpose; lint must not fail when a new one comes out.
        disable += listOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion")
    }

    testOptions {
        unitTests {
            isReturnDefaultValues = true
            // Robolectric reads the app's real resources. The screen tests write their pictures to build/screens.
            isIncludeAndroidResources = true
            all {
                it.systemProperty("roborazzi.test.record", "true")
                // Robolectric cannot open its Android jar below a folder with a space in its name; on Windows
                // %TEMP% has the short name of such a home folder.
                val temp = System.getenv("TEMP")
                if (' ' in System.getProperty("user.home") && temp != null) it.systemProperty("maven.repo.local", "$temp\\robolectric")
            }
        }
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.animation)
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.core.ktx)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.credentials)
    implementation(libs.credentials.play.services)
    implementation(libs.googleid)
    implementation(libs.mapbox.maps)
    implementation(libs.okhttp)
    implementation(libs.serialization.json)
    implementation(libs.coroutines.android)
    implementation(libs.coil.compose)
    implementation(libs.coil.okhttp)

    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
    // Screens rendered on the JVM (src/test/.../ui).
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.mockwebserver)
    debugImplementation(libs.compose.ui.test.manifest)
}
