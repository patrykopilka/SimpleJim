import com.android.build.api.artifact.SingleArtifact
import javax.xml.parsers.DocumentBuilderFactory

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}

android {
    namespace = "com.simplejim.tracker"
    // Compose needs the 37.1 SDK to compile. Android 16 remains the runtime target.
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "com.simplejim.tracker"
        minSdk = 26
        targetSdk = 36
        versionCode = 4
        versionName = "1.2.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    sourceSets.getByName("androidTest").assets.directories.add("../data/schemas")

    buildTypes {
        debug {
            // Android Studio uses each developer's own debug key and optional private assets.
            applicationIdSuffix = ".local"
        }

        create("preview") {
            // GitHub signs this unsigned APK on a separate runner, after verification.
            applicationIdSuffix = ".preview"
            versionNameSuffix = "-test"
            matchingFallbacks += "release"
        }

        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

// Inspect the manifest after Android has combined the app and all its libraries.
abstract class CheckOfflineManifest : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val source: RegularFileProperty

    @get:OutputFile
    abstract val checked: RegularFileProperty

    @TaskAction
    fun verify() {
        val file = source.get().asFile
        val xml = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        }.newDocumentBuilder().parse(file)
        val elements = xml.documentElement.childNodes
        for (index in 0 until elements.length) {
            val element = elements.item(index) as? org.w3c.dom.Element ?: continue
            if (!element.tagName.startsWith("uses-permission")) continue
            val permission = element.getAttributeNS("http://schemas.android.com/apk/res/android", "name")
            check(permission != "android.permission.INTERNET") {
                "SimpleJim must stay offline. Remove android.permission.INTERNET from the app or its dependencies."
            }
        }
        file.copyTo(checked.get().asFile, overwrite = true)
    }
}

androidComponents {
    val buildNumber = providers.gradleProperty("testBuildNumber").map { it.toInt() }.orElse(1)
    onVariants { variant ->
        if (variant.buildType == "preview") {
            variant.outputs.forEach { it.versionCode.set(buildNumber) }
        }
        val check = tasks.register<CheckOfflineManifest>("check${variant.name.replaceFirstChar { it.uppercase() }}Offline")
        variant.artifacts.use(check)
            .wiredWithFiles(CheckOfflineManifest::source, CheckOfflineManifest::checked)
            .toTransform(SingleArtifact.MERGED_MANIFEST)
    }
}

dependencies {
    implementation(project(":domain"))
    implementation(project(":data"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.icons)
    implementation(libs.material)

    testImplementation(libs.junit)
    testImplementation(libs.json)
    androidTestImplementation(libs.room.runtime)
    // The test APK shares the debug app runtime. Room migration bundles require serialization 1.8.1.
    debugImplementation(libs.serialization.core)
    androidTestImplementation(libs.room.testing)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.test.runner)

    debugImplementation(libs.compose.ui.tooling)
    debugImplementation(libs.compose.ui.test.manifest)
}
