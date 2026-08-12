plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val faceSdkJar = layout.projectDirectory.file("lib/AlcheraFaceSDK.jar")
val requiredFaceSdkFiles = listOf(
    faceSdkJar.asFile,
    layout.projectDirectory.file("lib/armeabi-v7a/libAlcheraFaceSDK.so").asFile,
    layout.projectDirectory.file("lib/armeabi-v7a/libAlcheraFaceSDKJava.so").asFile,
    layout.projectDirectory.file("lib/arm64-v8a/libAlcheraFaceSDK.so").asFile,
    layout.projectDirectory.file("lib/arm64-v8a/libAlcheraFaceSDKJava.so").asFile,
    layout.projectDirectory.file("src/main/assets/facesdk-model-manifest.properties").asFile,
    layout.projectDirectory.file("src/main/assets/warmup/min_face.jpg").asFile,
)

val validateFaceSdkDistribution by tasks.registering {
    inputs.files(requiredFaceSdkFiles)
    inputs.dir(layout.projectDirectory.dir("src/main/assets/bin"))
    doLast {
        val missing = requiredFaceSdkFiles.filterNotTo(mutableListOf()) { it.isFile }
        val modelDirectory = layout.projectDirectory.dir("src/main/assets/bin").asFile
        if (!modelDirectory.isDirectory || modelDirectory.listFiles().isNullOrEmpty()) {
            missing += modelDirectory
        }
        check(missing.isEmpty()) {
            "FaceSDK 배포 파일이 없습니다:\n" + missing.joinToString("\n") { " - ${it.absolutePath}" }
        }
    }
}

android {
    namespace = "com.alchera.facesdk.device"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.alchera.facesdk.device.sample"
        minSdk = 21
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    splits {
        abi {
            isEnable = true
            reset()
            include("armeabi-v7a", "arm64-v8a")
            isUniversalApk = false
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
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

    kotlinOptions {
        jvmTarget = "17"
        freeCompilerArgs += "-Xjvm-default=all"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    sourceSets.named("main") {
        jniLibs.srcDir("lib")
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

tasks.named("preBuild") {
    dependsOn(validateFaceSdkDistribution)
}

// ModelManifestTest가 assets를 직접 읽으므로, model package나 manifest만 바뀌어도 test를 다시 돌려야 한다.
// 선언하지 않으면 Gradle이 test task를 UP-TO-DATE로 건너뛰어 등재 누락을 놓친다.
tasks.withType<Test>().configureEach {
    inputs.dir(layout.projectDirectory.dir("src/main/assets"))
        .withPropertyName("modelAssets")
        .withPathSensitivity(PathSensitivity.RELATIVE)
}

dependencies {
    implementation(project(":engine-core"))
    implementation(files(faceSdkJar))

    val composeBom = platform("androidx.compose:compose-bom:2025.10.01")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation("androidx.exifinterface:exifinterface:1.4.2")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    // Server Mode의 Face Server 연동. OkHttp 4.x는 minSdk 21을 지원한다.
    val retrofitVersion = "2.11.0"
    implementation("com.squareup.retrofit2:retrofit:$retrofitVersion")
    implementation("com.squareup.retrofit2:converter-gson:$retrofitVersion")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.squareup.okhttp3:logging-interceptor:4.12.0")

    // CameraX 1.5 camera-view transitively raises minSdk to 23. Keep 1.4.x so
    // the device sample remains usable on API 21/22 hardware.
    val cameraXVersion = "1.4.2"
    implementation("androidx.camera:camera-core:$cameraXVersion")
    implementation("androidx.camera:camera-camera2:$cameraXVersion")
    implementation("androidx.camera:camera-lifecycle:$cameraXVersion")
    implementation("androidx.camera:camera-view:$cameraXVersion")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
}
