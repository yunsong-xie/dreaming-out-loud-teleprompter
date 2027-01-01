plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "com.dreamingoutloud.prompter"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.dreamingoutloud.prompter"
        minSdk = 33
        targetSdk = 36
        versionCode = 3
        versionName = "0.3"
    }
    // The key and its password file are never in git. Keep both: updates need the same key.
    val key = file(System.getenv("PROMPTER_KEY") ?: "../signing-key.jks"); val pass = File(key.path.removeSuffix(".jks") + ".password")
    if (key.exists() && pass.exists()) signingConfigs { create("own") { storeFile = key; storePassword = pass.readText().trim(); keyAlias = "prompter"; keyPassword = storePassword } }
    buildTypes {
        release { signingConfig = signingConfigs.findByName("own"); ndk { abiFilters += "arm64-v8a" } }
        debug { applicationIdSuffix = ".debug"; ndk { abiFilters += "x86_64" } }
    }
    androidResources { noCompress += listOf("onnx") }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { buildConfig = true }
    // LISTEN_LIB = folder with the Linux build of the listener, LISTEN_WAVS = folder with en.pcm and zh.pcm
    testOptions { unitTests { isReturnDefaultValues = true; all { t -> System.getenv("LISTEN_LIB")?.let { t.jvmArgs("-Djava.library.path=$it") }; t.testLogging.showStandardStreams = true } } }
    lint { checkReleaseBuilds = false }
}
dependencies {
    implementation(files("libs/sherpa-onnx-1.12.21.aar"))
    implementation("com.google.zxing:core:3.6.0") // reads the pairing code
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20261213")
}
