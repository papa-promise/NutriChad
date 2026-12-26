plugins {
    alias(libs.plugins.android)
    alias(libs.plugins.kotlin)
    alias(libs.plugins.compose)
    alias(libs.plugins.serialization)
    alias(libs.plugins.ksp)
}
android {
    namespace = "app.nutrichad"
    compileSdk = 35
    defaultConfig {
        applicationId = "app.nutrichad"
        minSdk = 26
        targetSdk = 35
        versionCode = 26
        versionName = "0.4.16"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    val keyDir = file(System.getenv("NUTRICHAD_SIGNING_DIR") ?: "${System.getProperty("user.home")}/.nutrichad-tools/signing")
    if (keyDir.resolve("release.p12").isFile && keyDir.resolve("password").isFile) {
        val signing = signingConfigs.create("distribution") {
            storeFile = keyDir.resolve("release.p12")
            storePassword = keyDir.resolve("password").readText().trim()
            keyAlias = "nutrichad"
            keyPassword = storePassword
        }
        buildTypes.getByName("release").signingConfig = signing
    }
    buildTypes {
        getByName("debug") { applicationIdSuffix = ".debug" }
        create("staging") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
    }
    sourceSets["main"].assets.srcDir("../themes")
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
ksp { arg("room.schemaLocation", "$projectDir/schemas") }
dependencies {
    implementation(libs.activity)
    implementation(libs.zxing)
    implementation(libs.material)
    implementation(libs.room)
    implementation(libs.json)
    ksp(libs.compiler)
    testImplementation(libs.junit)
    androidTestImplementation(libs.runner)
    androidTestImplementation(libs.uitest)
}

// Isolated emulator capture only; leave all application sources on main.
android.defaultConfig.testInstrumentationRunnerArguments["class"]="app.nutrichad.BaselineTest"
val fetchScreens=tasks.register<Exec>("fetchScreens") {
    val out=layout.buildDirectory.dir("reports/androidTests/frames").get().asFile
    doFirst { out.mkdirs() }
    commandLine(System.getenv("ANDROID_HOME")+"/platform-tools/adb","pull","/sdcard/Pictures/ncframes/.",out.absolutePath)
}
tasks.matching { it.name=="connectedDebugAndroidTest" }.configureEach { finalizedBy(fetchScreens) }
