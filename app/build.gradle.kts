import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

val keystoreProperties = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) {
        file.inputStream().use { load(it) }
    }
}

// AMap key comes from local.properties (git-ignored) or an environment variable; never hardcoded.
val amapApiKey: String = run {
    val local = Properties().apply {
        val file = rootProject.file("local.properties")
        if (file.exists()) {
            file.inputStream().use { load(it) }
        }
    }
    (local.getProperty("AMAP_API_KEY") ?: System.getenv("AMAP_API_KEY")).orEmpty().trim()
}

// The official Maven artifact is a JAR carrying lib/<abi>/*.so and assets/; AGP only packages
// native libs and assets from source sets, so both are unpacked into generated source folders.
val amapBundle: Configuration by configurations.creating {
    isCanBeConsumed = false
    isCanBeResolved = true
}

val amapJniDir = layout.buildDirectory.dir("generated/amap/jniLibs")

val extractAmapNative = tasks.register<Copy>("extractAmapNativeLibs") {
    from(provider { zipTree(amapBundle.singleFile) }) {
        include("lib/**")
        eachFile { path = path.removePrefix("lib/") }
        includeEmptyDirs = false
    }
    into(amapJniDir)
}

android {
    namespace = "com.quabtun.louji"
    compileSdk = 34
    buildToolsVersion = "34.0.0"

    defaultConfig {
        applicationId = "com.quabtun.louji"
        minSdk = 24
        targetSdk = 34
        versionCode = 48
        versionName = "2.9.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables.useSupportLibrary = true

        buildConfigField("String", "GITHUB_OWNER", "\"Quabtun\"")
        buildConfigField("String", "GITHUB_REPO", "\"louji\"")
        buildConfigField(
            "String",
            "UPDATE_API",
            "\"https://api.github.com/repos/Quabtun/louji/releases/latest\"",
        )
        // Only a boolean is exposed: the key itself stays in local.properties / the manifest.
        manifestPlaceholders["AMAP_API_KEY"] = amapApiKey
        buildConfigField("Boolean", "HAS_AMAP_KEY", (amapApiKey.isNotBlank()).toString())
        // The bundled .so name tracks the AMap map version in the version catalog.
        val amapMapVersion = libs.versions.amap.get().substringBefore("_")
        buildConfigField(
            "String",
            "AMAP_NATIVE_LIB",
            "\"AMapSDK_MAP_v${amapMapVersion.replace('.', '_')}\"",
        )
    }

    signingConfigs {
        if (keystoreProperties.getProperty("storeFile") != null) {
            create("release") {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = signingConfigs.findByName("release")
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
    }

    splits {
        abi {
            // Per-ABI APKs keep real devices from downloading the x86 emulator .so blobs;
            // the universal APK stays available as the fallback.
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a")
            isUniversalApk = true
        }
    }

    sourceSets {
        getByName("main") {
            // AGP packages the AMap JAR's assets/ as APK assets automatically; only the native
            // libs under lib/<abi>/ need a real jniLibs folder.
            jniLibs.srcDir(amapJniDir)
        }
        getByName("androidTest").assets.srcDir("$projectDir/schemas")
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

    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.8"
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            // 注意：不要在此设置 -Dsun.jnu.encoding（Windows GBK + 中文目录会让 JDK 17
            // BuiltinClassLoader 找不到测试类，全部 ClassNotFoundException）。
            it.jvmArgs(
                "-Dfile.encoding=UTF-8",
                "-Dsun.stdout.encoding=UTF-8",
                "-Dsun.stderr.encoding=UTF-8",
            )
            it.systemProperty("file.encoding", "UTF-8")
        }
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.core.ktx)
    implementation(libs.lottie.compose)
    implementation(libs.compose.shimmer)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    implementation(libs.androidx.datastore.preferences)
    implementation(libs.coil.compose)

    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.androidx.camera.video)

    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.ui)

    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.exifinterface)
    implementation(libs.zip4j)
    implementation(libs.mlkit.text.recognition)
    implementation(libs.mlkit.text.recognition.chinese)
    implementation(libs.androidx.paging.runtime)
    implementation(libs.androidx.paging.compose)
    implementation(libs.androidx.room.paging)
    implementation(libs.amap.sdk)
    amapBundle(libs.amap.sdk)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)

    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.rules)
    androidTestImplementation(libs.androidx.test.core.ktx)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.room.testing)
    androidTestImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")

    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}

// Every variant needs the unpacked AMap native libs available before merging.
tasks.configureEach {
    if (name == "preBuild") {
        dependsOn(extractAmapNative)
    }
}
