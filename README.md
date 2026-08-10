# FaceSDK Android Test

IoT·전용 Android 장비에서 FaceSDK를 `.aar` 없이 직접 통합하고, 초기화 비용과 실행 구성을 관찰할 수 있는 Kotlin/Jetpack Compose reference sample입니다.

후속 개발 시에는 [개발 가이드](DEVELOPMENT_GUIDE.md)의 구조별 수정 위치, SDK lifecycle 규칙, 검증 checklist를 함께 확인합니다.

사용자 흐름은 기존 Sample을 기준으로 다음처럼 구성합니다.

```text
시작 → 앨범에서 기준 사진 선택 → Client/Server Mode 선택
    → 원형 가이드 기반 촬영 → 검출/Liveness 결과
```

`Server Mode`는 고객사 Server API의 연결 경계를 보여주지만, endpoint와 인증 규격이 제공되지 않은 현재 상태에서는 network 요청을 보내지 않습니다. 선택한 기준 사진도 현재 UI preview에만 사용하며 feature 비교는 수행하지 않습니다.

앨범 이미지는 EXIF 방향을 반영해 최대 2048px로 정규화한 뒤 native `DetectFaceInSingleImage()`로 얼굴을 검출합니다. 기존 AAR의 `ALCImageUtil.croppedFace()` 계산과 동일하게 얼굴 box에 ratio `0.25` 여백을 적용하고 width `150`으로 resize한 JPEG를 화면과 이후 단계에 보관합니다. 촬영 화면은 조건을 만족한 frame이 3회 연속 확인되면 수동 버튼 없이 자동으로 결과 화면으로 이동합니다.

## 핵심 구조

```text
app (Android/Compose)
 ├─ ui                  Config 편집, lifecycle/결과/진단 표시
 ├─ camera              CameraX → 독립 NV21 buffer
 ├─ engine              FaceSDK JAR/JNI adapter, 직렬화된 native lifecycle
 └─ model               manifest 기반 model 설치·SHA-256 검증·cache
          │
          ▼
engine-core (pure Kotlin)
 ├─ FaceEngine          고객 코드가 의존할 lifecycle contract
 ├─ SdkConfig           immutable initialization snapshot
 └─ EngineResult        typed error/result
```

`engine-core`는 Android UI와 FaceSDK JAR에 의존하지 않습니다. 고객사 UI가 XML/View이거나 headless Service여도 같은 contract를 사용할 수 있습니다. `app`은 구현 예시이며 SDK public API가 아닙니다.

## 지원 범위

| 항목 | 설정 |
|---|---|
| Language | Kotlin 2.1.20 |
| Build | Gradle 8.11.1 / AGP 8.9.1 / JDK 17 |
| Android | minSdk 21 / targetSdk 35 / compileSdk 36 |
| UI | Jetpack Compose, Compose BOM 2025.10.01 |
| Camera | CameraX 1.4.2 |
| ABI | `armeabi-v7a`, `arm64-v8a` |
| Native SDK | FaceSDK 1.17.7 |

CameraX 1.5.0은 `camera-view` 경로에서 minSdk 23을 요구하므로 API 21/22 장비 호환을 위해 1.4.2를 사용합니다.

## 빌드 준비

고객사는 SDK와 model/license를 아래 고정 경로에 배치합니다. 별도 절대 경로나 `gradle.properties` 설정은 사용하지 않습니다.

```text
app/
├─ lib/
│  ├─ AlcheraFaceSDK.jar
│  ├─ armeabi-v7a/
│  │  ├─ libAlcheraFaceSDK.so
│  │  └─ libAlcheraFaceSDKJava.so
│  └─ arm64-v8a/
│     ├─ libAlcheraFaceSDK.so
│     └─ libAlcheraFaceSDKJava.so
└─ src/main/assets/
   ├─ bin/                       # model 및 고객별 license.cer
   ├─ facesdk-model-manifest.properties
   └─ warmup/min_face.jpg
```

Gradle은 `app/lib/AlcheraFaceSDK.jar`를 Java dependency로 사용하고 `app/lib`를 `jniLibs` source path로 사용합니다. `ModelStore`는 APK의 `assets/bin`을 읽습니다. `validateFaceSdkDistribution` task가 JAR, 두 ABI의 core/JNI `.so`, model, manifest, warm-up image 누락을 build 전에 검사합니다.

SDK binary, model, license는 고객사 배포물이며 Git 대상에서 제외됩니다. SDK/model package를 교체하면 `facesdk-model-manifest.properties`의 model ID, SDK version, 파일별 SHA-256도 함께 갱신해야 합니다.

```bash
./gradlew :engine-core:test :app:testDebugUnitTest :app:assembleDebug
```

ABI별 생성 APK:

```text
app/build/outputs/apk/debug/app-armeabi-v7a-debug.apk
app/build/outputs/apk/debug/app-arm64-v8a-debug.apk
app/build/outputs/apk/release/app-armeabi-v7a-release-unsigned.apk
app/build/outputs/apk/release/app-arm64-v8a-release-unsigned.apk
```

Release APK는 고객사 keystore로 signing한 뒤 배포합니다. Android Studio의 `Run`은 자동으로 debug signing된 장비 ABI APK를 선택하므로 별도 keystore가 필요하지 않습니다.

## Android Studio에서 실행

1. Android Studio에서 `facesdk-device-sample` 폴더를 project root로 엽니다.
2. Gradle Sync가 끝난 뒤 상단 Run configuration에서 repository에 포함된 `app`을 선택합니다.
3. 연결 장비를 선택하고 Run을 누릅니다. 연결 장비 ABI에 맞는 debug APK가 자동 설치됩니다.

공유 Run configuration은 `.run/app.run.xml`에 있습니다. Build 또는 APK 설치 중에는 Android Studio의 Run 버튼이 일시적으로 비활성화되며, 이 상태는 configuration 오류가 아닙니다. 계속 비활성화되면 Gradle Sync 완료 여부, 선택 module이 `FaceSDKDeviceSample.app`인지, `adb devices`에서 장비가 `device` 상태인지 확인합니다.

CLI 설치도 가능합니다.

```bash
./gradlew :app:installDebug
```

## APK 용량

동일 장비용 APK끼리 비교해야 합니다. 2026-08-10 로컬 산출물 기준은 다음과 같습니다.

| 산출물 | ABI | 크기 |
|---|---:|---:|
| 기존 Sample debug | ARM64 | 약 21MB |
| 새 Sample debug | ARM64 | 약 25MB |
| 새 Sample debug | ARM32 | 약 24MB |
| 새 Sample release (R8/resource shrink) | ARM64 | 약 14MB |
| 새 Sample release (R8/resource shrink) | ARM32 | 약 13MB |

기존의 약 37MB universal debug APK는 ARM32/ARM64 native library를 모두 포함하고 R8이 적용되지 않은 개발 산출물이었습니다. APK 내부의 큰 비중은 FaceSDK native library와 model/license입니다. 비교 가능한 ARM64 debug의 약 4MB 차이는 Compose, CameraX 및 새 진단/runtime code가 함께 포함된 차이이므로 Compose만의 증가분으로 단정할 수 없습니다. 현재는 universal APK 생성을 끄고 ABI split을 적용했으며, 사용하지 않는 Compose icon/tooling dependency도 제거했습니다.

고객사 배포 용량 평가는 debug APK가 아니라 signing된 ABI별 release APK 또는 App Bundle의 device-specific download size로 수행해야 합니다.

## 고객사 lifecycle

```kotlin
val config = SdkConfig(
    enabledFeatures = SdkConfig.REQUIRED_FEATURES,
    policy = PolicyConfig(validationProfile = ValidationProfile.GENERAL),
    warmupMode = WarmupMode.ENABLED_FEATURES,
)

when (val initialized = engine.initialize(config, observer)) {
    is EngineResult.Success -> Unit // READY 이후 detectFace 허용
    is EngineResult.Failure -> handle(initialized.error)
}

val result = engine.detectFace(frame)
engine.close()
```

상태 흐름은 아래처럼 고정됩니다.

```text
NEW → PREPARING_MODEL → INITIALIZING_CORE → ENABLING_FEATURES
    → WARMING_UP(optional) → READY → CLOSED
                              └────→ FAILED
```

- `SdkConfig`는 `initialize()` 호출 시 snapshot으로 고정됩니다.
- 같은 engine instance의 native 호출은 `Mutex`로 직렬화됩니다.
- `CLOSED` 또는 `FAILED` instance는 재사용하지 않고 `FaceEngineOwner`가 새 instance를 만듭니다.
- Camera frame은 `ImageProxy` 소유 메모리를 참조하지 않고 NV21 `ByteArray`로 복사한 뒤 즉시 `close()`합니다.
- 모든 SDK result는 `null`, `last_error`, 빈 face list를 확인하고 `EngineResult.Failure`로 변환합니다.

## Model과 초기화 비용 통제

`facesdk-model-manifest.properties`는 model set ID, SDK version, 파일별 SHA-256을 보관합니다. 최초 실행은 app-private storage의 staging directory에 복사·검증한 뒤 최종 directory로 전환합니다. 다음 실행은 receipt가 일치하면 검증된 cache를 재사용합니다.

Sample UI에서는 고객이 Initialize/Warm-up 순서를 직접 조작하지 않습니다. 시작 시 전체 `bin` directory를 model path로 전달하고 `DETECTION + ATTRIBUTE`를 활성화한 뒤 자동 warm-up합니다. Client Mode를 선택하면 설정에서 허용한 `FEATURE + LIVENESS` extension을 추가한 config로 안전하게 reinitialize하고 자동 warm-up합니다. extension model/license가 없으면 `Enable()`의 native error를 화면에 표시합니다. Warm-up image에 얼굴이 없더라도 detection 호출 자체의 예열은 인정하여 SDK `READY` 전환을 막지 않으며, 얼굴이 검출된 경우에만 extension별 warm-up을 추가 수행합니다.

Validation preset은 `DISABLED`, 기존 AAR 기준의 `GENERAL`, 고객 숫자 입력을 받는 `CUSTOM`으로 구성합니다. `FINANCE`, `ENTERANCE` preset은 제거했습니다. CUSTOM은 pitch min/max, yaw/roll max, 얼굴 width/height 비율, 중앙 위치 허용률을 직접 입력하며 `SdkConfigValidator`가 범위를 검사합니다.

```kotlin
val customPolicy = PolicyConfig(
    validationProfile = ValidationProfile.CUSTOM,
    customValidationRules = GENERAL_VALIDATION_RULES.copy(
        yawMax = 15f,
        faceWidthMinRate = 0.25f,
    ),
)
```

## 기존 AAR Sample 대비 변경

| Before | After |
|---|---|
| AAR가 SDK와 integration policy를 함께 은닉 | JAR/JNI adapter와 policy를 source로 노출 |
| Activity 중심 초기화/종료 | `FaceEngine`의 명시적 lifecycle |
| 설정 변경 시 적용 시점이 불명확 | immutable initialization snapshot |
| AAR 내부 validation preset | `GENERAL` source policy 공개 + 고객 `CUSTOM` 숫자 입력 |
| Initialize/Warm-up을 사용자가 직접 선택 | 시작/Mode 선택 시 활성 기능 기준 자동 실행 |
| model copy/version 관계가 불명확 | model manifest, hash, cache receipt |
| UI thread와 native 호출 결합 가능 | ViewModel coroutine + native call serialization |
| 오류 문자열 위주 | stage/code/native error가 포함된 typed error |

## 하위 호환성 영향

- 기존 모바일용 `FaceSdkPro.aar` public API는 이 sample에서 변경하지 않습니다. 기존 고객은 AAR 경로를 계속 사용할 수 있습니다.
- 새 장비용 contract는 기존 AAR API와 binary/source compatible하지 않습니다. 마이그레이션 시 import, 초기화, frame 입력, 종료 코드를 변경해야 합니다.
- `SdkConfig`의 기본 필수 기능은 `DETECTION`에서 `DETECTION + ATTRIBUTE`로 변경되었습니다. 기존 신규-contract 시험 코드를 이미 사용 중이라면 config 변경이 필요합니다.
- 이전 장비 Sample draft의 `ValidationProfile.FINANCE`, `ENTRANCE`는 제거되어 해당 enum을 사용한 시험 코드는 source compatible하지 않습니다. 고객 기준은 `CUSTOM`과 `customValidationRules`로 이전해야 합니다.
- 기존 XML sample의 minSdk 16과 달리 이 Compose sample은 minSdk 21입니다. API 16~20 장비는 별도 View-based UI module이 필요하지만 `engine-core` contract는 재사용할 수 있습니다.
- `SdkConfig`, `FaceEngine`, `EngineErrorCode`를 고객 공개 API로 확정하기 전 semantic versioning과 deprecation 정책 검토가 필요합니다.

## 실제 장비 검증 체크리스트

- ARM32/ARM64 각 chipset에서 cold/warm process의 단계별 초기화 시간
- `WarmupMode`별 첫 inference latency, steady-state FPS, CPU/RAM/thermal
- 전면 camera rotation/mirror 및 vendor별 YUV row/pixel stride
- 앱 background/foreground, camera disconnect, 권한 거부, storage 부족
- model/license 손상, 버전 불일치, native library load 실패
- Release/R8 APK의 기능별 결과와 장시간 반복 실행 후 native memory 증가
- croppedFace를 이용한 기준 사진 feature 추출과 촬영 얼굴 비교 threshold 검증
- 고객사 Server API endpoint, 인증, timeout/retry, 개인정보 전송 정책 검증

현재 확인하지 못한 리스크: 실제 IoT 장비의 camera HAL/rotation 차이, SDK license의 장비별 동작, ARM32 native runtime 결과, warm-up image 유효성 및 장시간 thermal 성능은 로컬 빌드만으로 검증할 수 없습니다. 앨범 기준 사진의 SDK 검출/feature 비교와 실제 Server 통신은 아직 구현 범위에 포함되지 않았습니다.

## Compose 선택

새 sample의 canonical UI는 Compose로 유지합니다. 설정 중심 화면의 상태 표현과 고객사 수정 가독성이 좋고 Android의 현재 UI 방향에 부합합니다. 단, Compose 자체가 native inference 성능을 개선하지는 않으므로 Release build, Baseline Profile, 실제 장비 Macrobenchmark를 별도로 적용해야 합니다. XML 수요가 확인되면 SDK를 복제하지 않고 동일 `engine-core`를 사용하는 얇은 View sample만 추가합니다.
