import java.util.zip.ZipFile

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val faceSdkJar = layout.projectDirectory.file("lib/AlcheraFaceSDK.jar")
// COUNTER 슬롯 라이선스 빌드: 활성화(ReadCounterFile)에 LicenseActivator가 필요하다.
// COUNTER 배포본은 arm64-v8a .so만 제공한다.
val licenseActivatorJars = listOf(
    layout.projectDirectory.file("lib/LicenseActivator.jar"),
    layout.projectDirectory.file("lib/commons-codec-1.15.jar"),
)
val requiredFaceSdkFiles = listOf(
    faceSdkJar.asFile,
    *licenseActivatorJars.map { it.asFile }.toTypedArray(),
    layout.projectDirectory.file("lib/arm64-v8a/libAlcheraFaceSDK.so").asFile,
    layout.projectDirectory.file("lib/arm64-v8a/libAlcheraFaceSDKJava.so").asFile,
    layout.projectDirectory.file("lib/arm64-v8a/libLicenseActivator.so").asFile,
    layout.projectDirectory.file("lib/arm64-v8a/libLicenseActivatorJava.so").asFile,
    // 라이선스 파일은 고객·발급 회차마다 바뀐다. 이름만 고정이므로 있는지만 본다.
    layout.projectDirectory.file("src/main/assets/bin/license.cer").asFile,
    layout.projectDirectory.file("src/main/assets/bin/1").asFile,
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
            include("arm64-v8a")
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

// R8 full mode(AGP 8 기본값)는 generic signature로만 참조되는 type을 도달 불가로 판단한다.
// Face Server 응답 DTO는 Retrofit의 `Response<T>`에만 등장하므로, keep 규칙이 없으면
// class가 통째로 사라지고 Server Mode가 release build에서만 조용히 깨진다.
// debug build로는 재현되지 않으므로 packaging된 dex를 직접 확인한다.
val verifyReleaseJsonKeys by tasks.registering {
    val contract = layout.projectDirectory.file(
        "src/main/java/com/alchera/facesdk/device/server/FaceServerContract.kt",
    ).asFile
    val apkDirectory = layout.buildDirectory.dir("outputs/apk/release")
    // Android APK Release Mode
    inputs.file(contract)
    inputs.files(
        fileTree(apkDirectory.get().asFile) {
            include("*.apk")
        },
    ).withPropertyName("releaseApks")
    doLast {
        val expectedKeys = Regex("""@SerializedName\("([^"]+)"\)""")
            .findAll(contract.readText())
            .map { it.groupValues[1] }
            .toSortedSet()
        check(expectedKeys.isNotEmpty()) { "@SerializedName을 찾지 못했습니다: $contract" }

        val apks = apkDirectory.get().asFile.listFiles { file -> file.extension == "apk" }.orEmpty()
        check(apks.isNotEmpty()) { "검사할 release APK가 없습니다." }
        apks.forEach { apk ->
            // dex의 string table은 길이 prefix가 붙은 UTF-8이므로 byte를 그대로 훑는다.
            val dex = ZipFile(apk).use { zip ->
                zip.entries().toList()
                    .filter { it.name.startsWith("classes") && it.name.endsWith(".dex") }
                    .joinToString("") { entry ->
                        zip.getInputStream(entry).use { it.readBytes().toString(Charsets.ISO_8859_1) }
                    }
            }
            val missing = expectedKeys.filterNot { dex.contains(it) }
            check(missing.isEmpty()) {
                "R8이 Face Server DTO를 제거했습니다. ${apk.name}에 JSON key가 없습니다: $missing\n" +
                    "proguard-rules.pro의 @SerializedName keep 규칙을 확인하세요."
            }
        }
    }
}

// assembleRelease는 AGP가 evaluate 이후에 등록하므로 설정 시점에는 아직 없다.
afterEvaluate {
    tasks.named("assembleRelease") {
        finalizedBy(verifyReleaseJsonKeys)
    }
}

// ModelAssetsTest가 assets를 직접 읽으므로, model·license 파일만 바뀌어도 test를 다시 돌려야 한다.
// 선언하지 않으면 Gradle이 test task를 UP-TO-DATE로 건너뛰어 파일 누락을 놓친다.
tasks.withType<Test>().configureEach {
    inputs.dir(layout.projectDirectory.dir("src/main/assets"))
        .withPropertyName("modelAssets")
        .withPathSensitivity(PathSensitivity.RELATIVE)
}

dependencies {
    implementation(project(":engine-core"))
    implementation(files(faceSdkJar))
    implementation(files(licenseActivatorJars))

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
