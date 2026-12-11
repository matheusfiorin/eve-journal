plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.paparazzi)
}

// Firebase Cloud Messaging is optional: drop a google-services.json from the Firebase console into app/ to turn on
// background pushes from the wing room. Without it the plugin is not applied, FirebaseApp never initialises and the
// push code does nothing, so the build and the app work the same.
if (file("google-services.json").exists()) apply(plugin = "com.google.gms.google-services")
// The e2e build has no Firebase: the file has no client for its package, and FCM would reach Google's servers outside
// the e2e network fence (core.api.HostGuard covers OkHttp only). Without the values FirebaseApp never initialises.
tasks.matching { it.name == "processE2eGoogleServices" }.configureEach { enabled = false }

// Release signing comes from CI secrets (see .github/workflows/android.yml); without them only debug builds are signed.
val keystore = System.getenv("ANDROID_KEYSTORE_PATH")?.let(::file)?.takeIf { it.exists() }

android {
    namespace = "com.echelon.eve"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.echelon.eve"
        minSdk = 29
        targetSdk = 36
        versionCode = (System.getenv("VERSION_CODE") ?: "1").toInt()
        versionName = System.getenv("VERSION_NAME") ?: "0.1.0"
        buildConfigField("String", "API_BASE", "\"https://eve-journal-api.eve-pilots-f6933080.workers.dev\"")
        // The public hosts the app calls itself, without the Worker. Every network URL starts from one of these bases
        // (tests/android-e2e-hosts.test.js), so the e2e build can send them all to its fake backend.
        buildConfigField("String", "ESI_BASE", "\"https://esi.evetech.net/\"")
        buildConfigField("String", "IMAGES_BASE", "\"https://images.evetech.net\"")
        buildConfigField("String", "EVESCOUT_BASE", "\"https://api.eve-scout.com\"")
        buildConfigField("String", "ZKILL_BASE", "\"https://zkillboard.com\"")
        // host:port the e2e build's HTTP clients are limited to (core.api.HostGuard); empty everywhere else.
        buildConfigField("String", "E2E_HOST", "\"\"")
        // The custom-scheme redirect the Worker sends after EVE SSO for client=android. One value per build type feeds
        // both the manifest's callback filter and BuildConfig, so the two cannot drift apart.
        val authScheme = "echelon"
        manifestPlaceholders["authScheme"] = authScheme
        buildConfigField("String", "AUTH_SCHEME", "\"$authScheme\"")
    }

    signingConfigs {
        if (keystore != null) create("release") {
            storeFile = keystore
            storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
            keyAlias = System.getenv("ANDROID_KEY_ALIAS")
            keyPassword = System.getenv("ANDROID_KEY_PASSWORD")
        }
    }

    buildTypes {
        // The static shortcuts (res/xml/shortcuts.xml) name the app's package, which the debug build suffixes.
        debug { applicationIdSuffix = ".debug"; resValue("string", "shortcut_package", "com.echelon.eve.debug") }
        release {
            resValue("string", "shortcut_package", "com.echelon.eve")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Without the release keystore (CI on a branch, a local build) the release build is signed with the debug key,
            // so the fast, minified APK can still be installed. Keep the debug APK for development only: it is much slower.
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
        // The emulator E2E build (docs/briefs/android-e2e-ci.md): debug, talking only to the fake backend
        // (android/e2e/server.mjs) at the host's 10.0.2.2, installed beside the other builds and signing in through its
        // own scheme. src/e2e allows cleartext to 10.0.2.2 only.
        create("e2e") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".e2e"
            matchingFallbacks += "debug"
            resValue("string", "shortcut_package", "com.echelon.eve.e2e")
            buildConfigField("String", "API_BASE", "\"http://10.0.2.2:8787\"")
            buildConfigField("String", "ESI_BASE", "\"http://10.0.2.2:8787/_esi/\"")
            buildConfigField("String", "IMAGES_BASE", "\"http://10.0.2.2:8787/_images\"")
            buildConfigField("String", "EVESCOUT_BASE", "\"http://10.0.2.2:8787/_evescout\"")
            buildConfigField("String", "ZKILL_BASE", "\"http://10.0.2.2:8787/_zkill\"")
            buildConfigField("String", "E2E_HOST", "\"10.0.2.2:8787\"")
            val authScheme = "echelon-e2e"
            manifestPlaceholders["authScheme"] = authScheme
            buildConfigField("String", "AUTH_SCHEME", "\"$authScheme\"")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
        resValues = true
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
        // Paparazzi loads layoutlib's android classes into its JVM, which makes OkHttp in a later test class pick its
        // Android platform: one JVM per test class keeps the two apart. Two of those JVMs run side by side (on 4+ cores):
        // each takes ~3 GB with layoutlib's native memory, which fits a 16 GB CI runner next to Gradle's and Kotlin's 4 GB.
        unitTests.all {
            it.maxHeapSize = "2g"; it.forkEvery = 1
            it.maxParallelForks = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 2)
            // Golden fixtures use en-US dates, times and number grouping (Locale.getDefault(FORMAT)),
            // whatever the developer machine's locale.
            it.systemProperty("user.language", "en")
            it.systemProperty("user.country", "US")
        }
    }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
}

// AGP 9 makes unit tests for the tested build type (debug) only; the e2e build type also gets its own, for the checks
// in src/testE2e that its hosts all point at the fake backend.
androidComponents {
    beforeVariants(selector().withBuildType("e2e")) { (it as com.android.build.api.variant.HasHostTestsBuilder).hostTests[com.android.build.api.variant.HostTestBuilder.UNIT_TEST_TYPE]?.enable = true }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        optIn.addAll("androidx.compose.material3.ExperimentalMaterial3Api", "androidx.compose.ui.text.ExperimentalTextApi", "androidx.compose.animation.ExperimentalSharedTransitionApi")
    }
}

// JVM unit tests can't load the Android .so files, so they run the planner bridge on quickjs-kt's desktop build,
// which has the same API and bundles a linux-x64 library.
configurations.matching { it.name.endsWith("UnitTestRuntimeClasspath") }.configureEach {
    exclude(group = "io.github.dokar3", module = "quickjs-kt-android")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    // Installs the baseline profiles (Compose's own and src/main/baseline-prof.txt) at install time on sideloaded APKs,
    // so the app runs compiled code from the first launch instead of interpreting it until the next idle maintenance.
    implementation(libs.androidx.profileinstaller)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.browser)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.work.runtime)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.foundation)
    implementation(libs.compose.animation)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.core)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.quickjs.android)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.messaging)
    implementation(libs.kotlinx.coroutines.play.services)
    debugImplementation(libs.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.androidx.work.testing)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.coil.test)
    testImplementation(libs.quickjs.jvm)
}
