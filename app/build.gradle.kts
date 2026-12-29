plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("com.google.devtools.ksp")
}

android {
    namespace = "com.lifestyletracker"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.lifestyletracker"
        minSdk = 34
        targetSdk = 36
        versionCode = 17
        versionName = "1.14-beta"
        // The public page for feedback and the manual. Empty in builds without one.
        buildConfigField("String", "PROJECT_PAGE", "\"${providers.gradleProperty("projectPage").getOrElse("")}\"")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        // "debug" is a separate app (".dev") used only for automatic tests.
        // The test tool uninstalls it afterwards, so it must never be the user's real app.
        debug {
            applicationIdSuffix = ".dev"
            resValue("string", "app_name", "Lifestyle DEV")
            ndk { abiFilters += listOf("arm64-v8a", "x86_64") } // x86_64 is for the virtual phone
        }
        // "release" is the app the user keeps. It is signed with this laptop's Android key.
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
            resValue("string", "app_name", "LifestyleTracker")
            ndk { abiFilters += "arm64-v8a" }
        }
    }

    buildFeatures {
        compose = true
        resValues = true
        buildConfig = true
    }

    sourceSets.getByName("androidTest").assets.directories.add("$projectDir/schemas")
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    // Newer Compose versions need Android SDK 37.1 or later; this laptop has 37.0.
    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.room:room-runtime:2.8.5")
    implementation("androidx.room:room-ktx:2.8.5")
    ksp("androidx.room:room-compiler:2.8.5")
    implementation("net.zetetic:sqlcipher-android:4.22.0@aar")
    implementation("androidx.sqlite:sqlite:2.7.1")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    // Runs Gemma on the phone.
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.21.0")
    // Runs Whisper and Parakeet on the phone. Not in Git because of its size. Download it into app/libs from
    // https://github.com/k2-fsa/sherpa-onnx/releases/tag/v2.0.4
    // SHA-256: 0a8a733aeec4da28f0a22375606ee1c7d8b9c7125babd707a9a0d4e3a3975087
    implementation(files("libs/sherpa-onnx-static-link-onnxruntime-2.0.4.aar"))

    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.room:room-testing:2.8.5")
}

/** Stops the build if a network permission reaches the finished app, for example through a library. */
abstract class CheckNoInternet : DefaultTask() {
    @get:InputFile abstract val manifest: RegularFileProperty
    @get:OutputFile abstract val report: RegularFileProperty

    @TaskAction fun check() {
        val permissions = Regex("<uses-permission[^>]*android:name=\"([^\"]+)\"")
            .findAll(manifest.get().asFile.readText()).map { it.groupValues[1] }.toList()
        val banned = permissions.filter { it in setOf("android.permission.INTERNET", "android.permission.ACCESS_NETWORK_STATE") }
        if (banned.isNotEmpty()) throw GradleException("This app must never have: $banned")
        report.get().asFile.writeText(permissions.sorted().joinToString("\n"))
    }
}

androidComponents {
    onVariants { variant ->
        val name = variant.name.replaceFirstChar { it.uppercase() }
        val check = tasks.register<CheckNoInternet>("check${name}NoInternet") {
            manifest.set(variant.artifacts.get(com.android.build.api.artifact.SingleArtifact.MERGED_MANIFEST))
            report.set(layout.buildDirectory.file("reports/permissions-${variant.name}.txt"))
        }
        tasks.matching { it.name == "assemble$name" }.configureEach { dependsOn(check) }
    }
}
