import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Revisal for Android: the same app as ios/Revisal (المنهج with the student's own free AI key, and the bundled
// banks of التحصيلي and القدرات). The release key is the author's and is never in this repository.
val sign = Properties().apply {
    val f = rootProject.file("../../../../signing/keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

// The question banks are the repository's own bank/ folder, the same files the iPhone app bundles.
val bankAssets = layout.buildDirectory.dir("generated/bankAssets").get().asFile
val copyBank by tasks.registering(Copy::class) {
    from(rootProject.file("../bank")) { exclude("**/.DS_Store") }
    into(File(bankAssets, "bank"))
}

// versionCode grows by itself: the base below plus the number of commits, so new content always gets a new number.
// versionName is raised by hand when features or fixes change.
fun gitText(vararg args: String): String? = runCatching {
    providers.exec {
        workingDir(rootDir)
        commandLine("git", *args)
        isIgnoreExitValue = true
    }.standardOutput.asText.get().trim()
}.getOrNull()
val commitCount = gitText("rev-list", "--count", "HEAD")?.toIntOrNull() ?: 0

// A release APK is built from committed code only: uncommitted changes would share the last build's number.
if (gradle.startParameter.taskNames.any { it.contains("Release") }) {
    require(commitCount > 0) { "The Git history is needed to number a release build." }
    require(gitText("status", "--porcelain", "--untracked-files=no") == "") { "Commit the changes first, then build the release APK." }
}

android {
    namespace = "com.ibnkabed.revisal"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.ibnkabed.revisal"
        minSdk = 26
        targetSdk = 36
        versionCode = 2 + commitCount     // the base is never lowered
        versionName = "1.3.4"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        create("release") {
            if (sign.getProperty("storeFile") != null) {
                storeFile = rootProject.file("../../../../signing/ibnkabed-release.jks")
                storePassword = sign.getProperty("storePassword")
                keyAlias = sign.getProperty("keyAlias")
                keyPassword = sign.getProperty("keyPassword")
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
    }

    sourceSets["main"].assets.srcDir(bankAssets)
    androidResources { noCompress += listOf("json") }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

tasks.named("preBuild") { dependsOn(copyBank) }

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.06.01")
    implementation(composeBom)
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.12.4")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    // Reads a book's text and cuts out a unit's pages (PDFKit on the iPhone)
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")

    androidTestImplementation(composeBom)
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
