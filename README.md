# FaceSDK Android Sample — COUNTER License

Alchera FaceSDK를 `.aar` wrapper 없이 JAR/JNI로 직접 통합하는 **Android reference sample**입니다.
USB 보안키(TrustKey T110)로 기기를 1회 활성화하는 **COUNTER 라이선스** 흐름과 얼굴 검출·liveness·1:1 얼굴 비교를 한 앱에서 시연하고, 고객사 개발자가 그대로 옮겨 쓸 수 있는 lifecycle contract(`engine-core`)를 제공합니다.

| | |
|---|---|
| 앱 이름 | `FaceSDK Android Test` (`com.alchera.facesdk.device.sample`) |
| 언어 / UI | Kotlin 2.1.20 / Jetpack Compose (BOM 2025.10.01) |
| Android | minSdk 21 · targetSdk 35 · compileSdk 36 · `arm64-v8a` |
| Native SDK | FaceSDK 1.17.7-14 COUNTER 라이선스 빌드 (SDKREL-888 fine-occlusion) |
| 라이선스 | COUNTER — `license.cer` + 사용 가능 횟수 목록 `1`, 첫 실행 때 보안키로 활성화(횟수 1회 차감) |

> **이 저장소에는 SDK binary, model, license 파일이 없습니다.** 고객사 배포물을 받아 [배포물 배치](#2-배포물-배치)의 경로에 직접 넣어야 빌드됩니다. 이유는 [보안과 저장소 정책](#보안과-저장소-정책)을 참고하세요.

## 목차

- [개요](#개요)
- [주요 기능](#주요-기능)
- [빠른 시작](#빠른-시작)
- [사용 흐름](#사용-흐름)
- [프로젝트 구조](#프로젝트-구조)
- [COUNTER 라이선스](#counter-라이선스)
- [아키텍처](#아키텍처)
- [촬영과 판정](#촬영과-판정)
- [Server 연동](#server-연동)
- [설정](#설정)
- [Guide 명칭 매핑](#guide-명칭-매핑)
- [테스트](#테스트)
- [문제 해결](#문제-해결)
- [용량](#용량)
- [호환성](#호환성)
- [보안과 저장소 정책](#보안과-저장소-정책)
- [알려진 이슈와 실장비 체크리스트](#알려진-이슈와-실장비-체크리스트)
- [기여](#기여)

---

## 개요

### 목적

기존 모바일 sample은 `FaceSdkPro.aar`가 SDK 호출, model 설치, 검사 정책을 함께 숨기고 있어서, IoT·전용 장비 고객사가 초기화 비용이나 실패 지점을 직접 다루기 어려웠습니다. 이 sample은 그 과정을 **source로 드러내는 것**이 목적입니다.

### 목표

1. **SDK를 직접 통합하는 기준 코드**: `AlcheraFaceSDK.jar` + `.so`만으로 `Initialize` → extension `Enable` → 검출 → 종료까지 동작합니다.
2. **COUNTER 라이선스 활성화 예제**: 보안키 연결·PIN·횟수 차감·재활성화 안내까지 실제 흐름을 그대로 보여 줍니다.
3. **고객 코드가 의존할 contract 분리**: `engine-core`는 Android UI와 SDK JAR에 의존하지 않는 순수 Kotlin module입니다. 고객사 UI가 XML/View이거나 headless Service여도 같은 contract를 씁니다.
4. **배포물 교체만으로 동작**: SDK·model·license는 파일만 바꾸고 다시 빌드하면 됩니다. 코드에 파일 목록·hash·버전을 적지 않습니다.
5. **관찰 가능성**: 단계별 초기화 시간, 추론 단계별 비용, 판정에 쓰인 실측값을 화면과 logcat에서 확인합니다.

### 대상 독자

- FaceSDK를 자사 Android 앱·장비에 통합하는 **고객사 개발자**
- COUNTER 라이선스를 배포·재발급하는 **내부 기술지원**
- 이 sample을 이어서 개발하는 **내부 개발자** → [개발 가이드](DEVELOPMENT_GUIDE.md)를 함께 봅니다.

### 범위 밖

- Face Server 암호화 경로(`encrypt_mode`)
- ARM32(`armeabi-v7a`): COUNTER 배포본에 `.so`가 없습니다.
- `app`의 UI·ViewModel은 구현 예시이며 SDK public API가 아닙니다.

## 주요 기능

| 기능 | 설명 |
|---|---|
| Client Mode | `FeatureExtension`·`AntispoofingExtension`까지 Enable해 단말에서 품질, liveness, 기준 사진과의 동일인 여부를 판정 |
| Server Mode | `AttributeExtension`만 Enable하고 `POST /compare`·`POST /liveness/multiframe/v2`로 Face Server에 판정 요청 |
| COUNTER 활성화 | 첫 실행 때 USB 보안키(CTAP2)로 사용 가능 횟수 1회를 차감하고 기기를 binding. 이후 실행은 키 없이 동작 |
| 결과 요약 | 판정(통과/실패/판정 중) + 실패 이유 1줄 + 핵심 수치 타일. 원시 수치는 "자세히 보기"에 접어 둠 |
| 화면 크기 대응 | 좁은 폭(320dp)·큰 글씨(fontScale 2.0)·가로 화면에서 글자가 잘리거나 겹치지 않게 배치 |
| 방향 자동 보정 | IoT 장비의 camera 회전값이 틀려도 4방향 검출로 정면을 찾아 저장 |
| 검사 preset | `GENERAL`/`FINANCE`/`ENTRANCE` + 숫자를 직접 넣는 `CUSTOM` |
| 진단 | 단계별 초기화 시간, 추론 단계별 평균 시간, frame 누락 원인을 logcat과 debug 화면에 표시 |
| 앨범 저장 | 촬영 원본 N장 + compare 2장을 `Pictures/FaceSDK Android Test`에 저장 |

## 빠른 시작

### 1. 요구 사항

| 항목 | 버전 |
|---|---|
| JDK | 17 (또는 Android Studio bundled JBR 21). JDK 26에서는 현재 Gradle 조합이 동작하지 않음 |
| Gradle / AGP | 8.11.1 / 8.9.1 (wrapper 포함) |
| 장비 | `arm64-v8a` Android 5.0(API 21) 이상, camera |
| 라이선스 활성화 | TrustKey T110 USB 보안키와 PIN (USB OTG 연결) |

### 2. 배포물 배치

고객사 배포물을 아래 **고정 경로**에 넣습니다. 절대 경로나 `gradle.properties` 설정은 쓰지 않습니다.

```text
app/
├─ lib/                              # SDK binary (Git 제외)
│  ├─ AlcheraFaceSDK.jar
│  ├─ LicenseActivator.jar
│  ├─ commons-codec-1.15.jar
│  └─ arm64-v8a/
│     ├─ libAlcheraFaceSDK.so
│     ├─ libAlcheraFaceSDKJava.so
│     ├─ libLicenseActivator.so
│     └─ libLicenseActivatorJava.so
└─ src/main/assets/
   ├─ bin/                           # model 전체 + license.cer + 1 (Git 제외)
   └─ warmup/min_face.jpg            # 저장소에 포함
```

- `bin/`에는 배포본의 model 파일을 **하위 폴더 없이 전부** 넣습니다(현재 40개, 약 47MB).
- `license.cer`와 `1`은 고객·발급 회차마다 다릅니다. 이름만 고정입니다.
- 누락되면 `validateFaceSdkDistribution` task가 build 전에 빠진 경로를 출력하고 멈춥니다.

### 3. 빌드

```bash
./gradlew :engine-core:test :app:testDebugUnitTest :app:assembleDebug
```

```text
app/build/outputs/apk/debug/app-arm64-v8a-debug.apk
app/build/outputs/apk/release/app-arm64-v8a-release-unsigned.apk
```

### 4. 실행

Android Studio:

1. repository root를 project로 엽니다.
2. Gradle Sync가 끝나면 Run configuration에서 `app`을 고릅니다(공유 설정 `.run/app.run.xml`).
3. 장비를 고르고 Run을 누릅니다. 장비 ABI에 맞는 debug APK가 설치됩니다.

CLI:

```bash
./gradlew :app:installDebug
```

Run 버튼이 계속 비활성화되면 Gradle Sync 완료 여부, module이 `FaceSDKDeviceSample.app`인지, `adb devices`에서 장비가 `device` 상태인지 확인합니다.

### 5. 첫 실행 — 기기 활성화

1. 앱을 켜면 SDK 준비가 시작되고, 활성화 파일 `2`가 없으면 보안키 연결을 기다립니다(60초).
2. T110을 연결하고 USB 권한을 허용한 뒤 키를 터치합니다(30초).
3. PIN을 입력하면 사용 가능 횟수가 **1회 차감**되고 `2`가 만들어집니다.
4. 다음 실행부터는 키 없이 시작합니다.

> **앱을 지우거나 앱 데이터를 지우면 `2`가 사라져 다음 실행에서 횟수를 1회 더 씁니다.** 시험 기기에서는 주의하세요. 자세한 규칙은 [COUNTER 라이선스](#counter-라이선스)에 있습니다.

## 사용 흐름

```text
시작 → 앨범에서 기준 사진 선택 → Client/Server Mode 선택
    → 원형 가이드 기반 촬영 → 결과(판정 · 이유 · 핵심 수치) → (선택) 자세히 보기
```

| 화면 | 사용자가 하는 일 | 보이는 것 |
|---|---|---|
| 시작 | 앱 실행, 시작 | 로고, SDK 상태, 시작 버튼. SDK는 화면이 뜨는 즉시 배경에서 준비 |
| 기준 사진 | 앨범에서 얼굴 사진 선택 | 검출된 얼굴 crop |
| Mode | Client / Server 선택 | 각 Mode의 판정 위치 설명 |
| 촬영 | 얼굴을 원에 맞춤 | 안내 문구 1줄, 위치·각도·품질 체크, 수집 진행률 |
| 결과 | 결과 확인 | `본인 확인 완료` / `본인 확인 실패` + 이유 1줄 + 얼굴 일치 %, 실제 얼굴, 얼굴 품질 |
| 자세히 보기 | 펼침 | On-device·Face Server 원시 수치, 저장 이미지 구성 |
| 설정 | 검사 preset, threshold, 수집 장수, Server URL | SDK 상태 요약(SDK, 라이선스 만료, COUNTER), 진단 정보(접힘) |

## 프로젝트 구조

```text
.
├─ app/                               Android 구현 예시 (Compose)
│  ├─ src/main/java/com/alchera/facesdk/device/
│  │  ├─ ui/              화면, ViewModel, 결과 요약(ResultSummary)
│  │  ├─ camera/          CameraX → 독립 NV21 buffer
│  │  ├─ engine/          FaceSDK JAR/JNI adapter, 직렬화된 native lifecycle
│  │  ├─ license/         COUNTER 활성화(USB CTAP2, PIN relay), 재활성화 안내
│  │  ├─ model/           assets/bin 설치(APK 갱신 시 재복사), 활성화 파일 2 이월
│  │  ├─ server/          Face Server multipart API (Retrofit/OkHttp)
│  │  ├─ storage/         촬영 frame 앨범(MediaStore) 저장
│  │  ├─ settings/        SharedPreferences 설정
│  │  └─ diagnostics/     logcat 지표
│  ├─ src/test/           JVM unit test
│  ├─ src/androidTest/    instrumented test (주의: 앱 데이터를 지움)
│  └─ src/debug/          compose test용 ComponentActivity 선언
├─ engine-core/                       순수 Kotlin contract (Android·SDK 의존 없음)
│  └─ FaceEngine · SdkConfig · FaceValidation · EngineResult · FrameOrientation
├─ tools/git-hooks/                   커밋 메시지 hook
├─ DEVELOPMENT_GUIDE.md               후속 개발 규칙·수정 위치·검증 절차
└─ README.md
```

## COUNTER 라이선스

### 활성화

`AndroidFaceEngine.initialize`는 native load 뒤, `Initialize` 직전에 매번 `CounterDeviceActivator`를 거칩니다. 상태는 `ACTIVATING`, 단계는 `DEVICE_ACTIVATION`으로 표시됩니다.

| 상황 | 동작 |
|---|---|
| model directory에 `2`가 있음 | 키를 읽지 않고 `SetDeviceBinding(device_id, "")` → `Initialize` |
| `2`가 없음(첫 실행) | `1` 읽기 → T110 연결(60초) → USB 권한 → 터치(30초) → PIN 입력 → 횟수 1회 차감(credential 삭제) → 차감 재확인 → `SetDeviceBinding(device_id, credIdHex)` → `Initialize`(여기서 `2` 생성) |
| 키 없음·권한 거부·PIN 취소·`0x2E` | `CUSTOMER_AUTH_FAILED`로 중단. 차감 전이면 남은 횟수는 그대로 |
| `2`가 있는데 `Initialize`가 `DeviceChanged`·`InvalidLicense` | `CUSTOMER_AUTH_FAILED`로 중단하고 "앱 데이터 삭제 후 재활성화"를 안내. 횟수 1회 차감 경고를 함께 표시. 앱이 `2`를 스스로 지우지 않음 |

`2`가 있는데 실패하는 경우는 두 가지입니다(`CounterRecovery`).

1. 다른 기기의 활성화 정보를 복사해 쓰려다 막힘 → `DeviceChanged`
2. 새로 배포된 `license.cer`·`1`이 기존 활성화와 맞지 않음 → `InvalidLicense`

기간 만료(`LicenseExpired`)는 재활성화로 풀리지 않으므로 데이터 삭제를 안내하지 않습니다.

- device_id는 `ANDROID_ID`입니다. 서명 키가 바뀌거나 기기를 초기화하면 값이 달라져 `DeviceChanged`가 나고, 재활성화에 횟수를 1회 더 씁니다.
- model·license를 교체해 APK를 다시 설치해도 `ModelStore`가 기존 `2`를 새 directory로 옮기므로 횟수를 다시 쓰지 않습니다.
- 횟수 차감은 되돌릴 수 없습니다. 발급·재발급·남은 횟수 확인은 관리자 앱(`license-admin`)을 씁니다.
- PIN은 로그와 상태에 남기지 않습니다.
- `license/fido/`와 `CounterFile.java`는 COUNTER 패키지 원본에서 package 줄만 바꿨습니다. 예외는 `Cbor.java` 한 곳입니다. `List.sort`가 API 24 이상이라 `SDK_INT` 분기를 넣었고, API 21~23에서는 `Collections.sort`로 같은 정렬을 합니다. 원본으로 덮어쓸 때 이 분기를 다시 넣어야 합니다.

### 라이선스 재배포

`license.cer`와 `1`을 `assets/bin`에 덮어쓰고 다시 빌드·설치합니다. `ModelStore`가 두 파일을 이전 설치본과 비교해 바뀌었는지 기록합니다(`PreparedModel.licenseUpdated`).

| 기기 상태 | 동작 |
|---|---|
| `2` 없음(첫 설치·데이터 삭제 후) | APK의 두 파일을 그대로 복사 → 첫 활성화 |
| `2` 있음, 두 파일이 이전과 같음 | 키 없이 `Initialize` |
| `2` 있음, 두 파일이 이전과 다름(재배포) | 새 파일로 바꾸고 `2`는 유지 → `Initialize` 시도. 같은 라이선스(기간 연장 등, unique_number 동일)면 통과. 다른 라이선스면 재활성화 안내 |

내용 검증은 SDK가 합니다. `1`은 `license.cer`의 unique_number와, `2`는 unique_number·device_id와 비교합니다.

Release APK는 고객사 keystore로 signing해 배포합니다. **signing key가 바뀌면 `ANDROID_ID`가 달라져** 이미 활성화된 기기도 재활성화가 필요합니다.

## 아키텍처

```text
app (Android/Compose)
 ├─ ui · camera · server · storage · settings
 ├─ engine     AndroidFaceEngine ─┐
 ├─ license    CounterDeviceActivator, CounterRecovery
 └─ model      ModelStore, LicenseFiles
                                  │ implements
                                  ▼
engine-core (pure Kotlin)
 ├─ FaceEngine          고객 코드가 의존할 lifecycle contract
 ├─ SdkConfig           immutable initialization snapshot
 ├─ FaceValidation      촬영 가이드 판정(ALCFaceResult 대응)
 └─ EngineResult        typed error/result (stage · code · native error)
```

### Lifecycle

```kotlin
val config = SdkConfig(
    enabledExtensions = SdkConfig.REQUIRED_EXTENSIONS,
    policy = PolicyConfig(validationProfile = ValidationProfile.GENERAL),
    warmupMode = WarmupMode.ENABLED_EXTENSIONS,
)

when (val initialized = engine.initialize(config, observer)) {
    is EngineResult.Success -> Unit // READY 이후 detect 호출 허용
    is EngineResult.Failure -> handle(initialized.error)
}

val result = engine.detectFaceInContinuousImage(frame)
engine.deinitialize()
```

```text
NEW → PREPARING_MODEL → ACTIVATING → INITIALIZING_CORE → ENABLING_EXTENSIONS
    → WARMING_UP(optional) → READY → DEINITIALIZED
                                └────→ FAILED
```

- `SdkConfig`는 `initialize()` 호출 시 snapshot으로 고정됩니다.
- 같은 engine instance의 native 호출은 `Mutex`로 직렬화됩니다.
- `DEINITIALIZED` 또는 `FAILED` instance는 재사용하지 않고 `FaceEngineOwner`가 새 instance를 만듭니다.
- Camera frame은 `ImageProxy` 소유 메모리를 참조하지 않고 NV21 `ByteArray`로 복사한 뒤 즉시 `close()`합니다.
- 모든 SDK result는 `null`, `last_error`, 빈 face list를 확인하고 `EngineResult.Failure`로 변환합니다.

### Model 설치

`ModelStore`는 APK의 `assets/bin` 전체를 app-private storage의 staging directory에 복사한 뒤 최종 directory(`files/facesdk/models/facesdk`)로 한 번에 전환합니다. 복사 도중 앱이 죽어도 반쪽 directory는 남지 않습니다.

다시 복사할지는 **APK가 새로 설치됐는지**로 정합니다. 최종 directory의 `.installed-apk`에 versionCode와 설치 시각(`PackageInfo.lastUpdateTime`)을 적어 두고, 다음 실행에서 지금 APK와 같으면 그대로 씁니다. 다시 빌드해 설치하면(같은 versionCode의 덮어쓰기 포함) 설치 시각이 바뀌므로 전체를 다시 복사합니다. 이때 활성화 파일 `2`는 새 directory로 옮기고, 이전 버전이 다른 이름으로 만든 directory는 지웁니다.

파일 내용이 올바른지는 이 앱이 아니라 SDK가 확인합니다. model이 맞지 않으면 `Initialize`·`Enable`이, 라이선스가 맞지 않으면 `Initialize`가 실패합니다.

### 초기화 비용 통제

**app이 켜지면 버튼을 누르기 전에 SDK를 미리 올립니다.** 실장비에서 init은 7.1초가 걸리고 그중 6초가 extension model 로딩이라, 버튼을 누른 뒤에 시작하면 그 시간을 사용자가 그대로 기다립니다. 아직 준비 중일 때 눌렀다면 요청을 기억했다가 끝나는 즉시 이동합니다(`DeviceSampleUiState.pendingStep`). 그래서 화면 이동을 막는 조건은 "engine이 바쁨"(`isInitializing`)이 아니라 "사용자가 요청한 전환을 기다리는 중"(`isAwaitingEngine`)입니다.

- 시작 시 `bin` directory 전체를 model path로 넘기고 `FEATURE + ANTISPOOFING`까지 Enable한 뒤 자동 warm-up합니다. 얼굴 검출은 SDK 기본 기능이라 Enable이 필요 없습니다.
- 최초 init과 warm-up은 한 번뿐입니다. Mode를 오가거나 설정을 바꾸면 `reconfigure()`가 살아 있는 instance에 값만 다시 적용합니다.
- threshold와 검사 기준은 SDK에 넣지 않고 Kotlin에서 비교하므로 SDK 호출이 필요 없습니다. 검출 설정은 실시간 setter가 있고, extension은 살아 있는 instance에도 `Enable()`할 수 있습니다.
- SDK에 `Disable()`이 없으므로 한 번 켠 extension은 그대로 두고 추론에서 쓸지만 config로 정합니다. Server Mode로 넘어가도 초기화는 일어나지 않습니다.
- 전체 초기화로 돌아가는 경우는 model set 교체뿐입니다.
- Warm-up image에 얼굴이 없어도 detection 호출 자체의 예열은 인정해 `READY` 전환을 막지 않고, 얼굴이 검출된 경우에만 extension별 warm-up을 추가합니다.

## 촬영과 판정

### 촬영 화면 배치

`PreviewView`를 남는 영역 전체에 채우고 `FILL_CENTER`로 중앙을 잘라 표시합니다. 고정 비율을 강제하면 세로로 긴 화면에서 preview가 상단 UI를 덮고 좌우에 흰 여백이 남습니다. 원형 가이드는 화면의 짧은 변을 기준으로 크기를 계산합니다. 통과 판정은 preview가 아니라 `ImageAnalysis` frame 좌표로 하므로, 화면에서 잘려 보이는 영역도 검출 대상에 포함됩니다.

가로 화면이고 높이가 480dp 미만이면 preview를 왼쪽, 패널(280dp)을 오른쪽에 두는 2단 배치로 바뀝니다.

### 안내 문구와 수치

- **가이드 원 위 배너**: `FaceResultCode`(= `ALCFaceResult`)에 대응하는 안내 문구. `OK`가 아니면 error 색이며, camera 자체가 실패하면 CameraX 오류 문구가 우선합니다. 회전 버튼과 한 줄에 놓이고 문구는 최대 2줄로 자릅니다.
- **하단 패널**: 기본은 진행률과 위치·각도·품질 체크 3개만 보입니다. "자세히 보기"를 펼치면 `실측값 / 기준값 · 판정` 형태의 원시 수치가 나옵니다. `Face quality`, `FAS quality`, `Landmark`, `Mask`, `Liveness`는 threshold와, `Pose`·`Size rate`·`Center offset`은 `FaceValidationRules`와 비교한 값입니다.

`Size rate`와 `Center offset`은 `FaceValidationResult.measurement`에서 가져옵니다. `FaceValidationInfo`는 통과 여부만 담고 있어 기준값을 얼마나 바꿔야 하는지 알 수 없기 때문입니다. 허용 오차가 `off`면 그 축의 중앙 정렬 검사를 하지 않는다는 뜻입니다(`facePositionWidthRate == 0`).

`Pipeline` 줄(engine 상태, 회전 각도, 누적 frame 수, 추론 실패 수, 추론 시간)은 debug build에서만 보입니다.

### 결과 요약

`ResultSummary.from(state)`가 화면 상태를 판정·이유·타일로 바꿉니다. Compose 바깥의 순수 함수라 `ResultSummaryTest`로 검증합니다.

- 판정: `PASS` / `FAIL` / `PENDING`(liveness·인코딩 확정 중)
- 실패 이유는 처음 걸리는 1개만 표시합니다: liveness 실패 → 얼굴 불일치 → 서버 오류 → 촬영 장수 부족 → `guideMessage`
- 타일: 얼굴 일치 %(Client는 `FaceMatch.confidence`, Server는 `similarity`), 실제 얼굴 확인됨/의심, 얼굴 품질 양호/미흡
- 판정 기준(threshold)은 바꾸지 않습니다. 요약은 표시만 바꿉니다.

### 분석 frame 해상도

`ImageAnalysis` 기본값은 640x480(4:3)이라 얼굴이 작게 잡히고 16:9 preview와 화각도 어긋납니다. `Preview`와 `ImageAnalysis`에 같은 `ResolutionSelector`로 16:9 / 1280x720을 요청합니다.

크기는 camera sensor 좌표(대부분 가로) 기준이라 코드에는 `Size(1280, 720)`으로 적습니다. 세로로 세운 장비에서는 `ImageProxy`가 1280x720 buffer와 `rotationDegrees=270`을 함께 주고, 그 값이 `GetInputImageFromNV21Buffer`의 `direction`이 되어 SDK 안에서 720x1280 `InputImage`로 회전됩니다. 지원하지 않는 장비는 가장 가까운 16:9로 내려가며, 실제 값은 `analysisResolution` log에 남습니다.

### 화면 방향 보정

CameraX의 `rotationDegrees`는 sensor 장착 각도와 display 회전으로 계산되는데, IoT 장비는 이 값이 실제 방향과 어긋나 영상이 눕거나 뒤집히는 경우가 있습니다.

**하나의 회전 모델.** 회전과 좌우반전은 순서를 바꿀 수 없으므로(`R(t)∘M == M∘R(-t)`) 화면과 SDK가 각자 각도를 계산하면 어긋납니다.

| 경로 | 순서 |
|---|---|
| SDK (`GetInputImageFromNV21Buffer`) | `direction`으로 회전한 뒤 `flipHorizontal` |
| 화면 (`PreviewView` + `graphicsLayer`) | `PreviewView`가 먼저 반전한 영상 위에 회전 |

같은 각도를 두 경로에 넣으면 90도에서 정확히 180도가 어긋납니다. 그래서 계산을 `engine-core`의 `FrameOrientation` 한 곳으로 모았습니다.

- `baseRotationDegrees`: `ImageProxy.imageInfo.rotationDegrees`
- `userRotationDegrees`: 자동 보정 또는 `↻` 버튼이 정한 보정각
- `sdkRotationDegrees` = base + user → `direction`
- `viewRotationDegrees` = 전면 camera일 때 `-user` → `graphicsLayer { rotationZ }`

`FrameOrientationTest`가 모든 base/user 조합에서 두 경로의 최종 방향이 같은지 검증합니다. 이 모델은 `Preview`와 `ImageAnalysis`의 `targetRotation`이 항상 같다는 전제 위에 있고, `CameraSession`이 `DisplayListener`로 둘을 함께 갱신합니다.

**자동 보정.** 저장된 보정값이 없으면 같은 NV21 buffer를 0/90/180/270으로 `FaceEngine.probeFaces()`에 넣고 얼굴이 가장 많이 검출된 방향을 고릅니다(동점이면 box가 큰 쪽).

- 한 후보가 5회 검출되면 확정하고, 30 frame 안에 아무것도 못 찾으면 `↻` 버튼을 안내합니다.
- `probeFaces()`는 검출만 하고 extension을 계산하지 않습니다.
- 확정값은 `DeviceSettingsStore`에 저장됩니다. 설정의 "보정 초기화 후 자동 보정"으로 다시 탐색합니다.
- `↻`로 각도를 바꾸면 `ResetTrackState()`와 촬영 진행 상황을 함께 초기화합니다.

### frame 변환 비용

`Nv21FrameConverter`가 `ImageProxy`를 NV21 buffer로 복사합니다.

- **행 단위 벌크 복사**: 픽셀마다 `ByteBuffer.get(index)`를 부르면 1280x720 한 장에 약 138만 번 접근합니다. 행마다 한 번 읽고, plane 전체가 연속이면 복사 한 번으로 끝냅니다.
- **buffer 재사용**: frame마다 1.38MB를 할당하면 30fps에서 초당 40MB가 넘어 GC가 추론을 밀어냅니다. 목적지 buffer 2장을 번갈아 씁니다.

`Nv21PlaneCopyTest`가 여러 stride/crop 조합에서 픽셀 단위 복사와 byte 단위로 같은지 확인합니다.

### 촬영 1회에 수집하는 이미지

| 파일 | 장수 | 내용 |
|---|---|---|
| `..._liveness1` ~ `_livenessN` | N | 조건을 만족한 frame의 원본 전체. Server Mode에서 liveness zip으로 전송 |
| `..._compare_image_b_livenessN` | 1 | 원본 마지막 장을 margin `0.33` / width `200`으로 `croppedFace`. `/compare`의 `image_b` |
| `..._compare_image_a_reference` | 1 | 기준 사진을 margin `0.25` / width `150`으로 `croppedFace`. `/compare`의 `image_a` |

- N은 설정의 "수집할 원본 frame 수"(1~20, 기본 4)입니다. 4보다 작으면 liveness 판정에 필요한 연속 4장이 모이지 않아 결과 화면에 그 사실을 표시합니다.
- 촬영 루프는 검사만 합니다. N장이 모이면 결과 화면에서 `finalizeRetainedFrames()`가 liveness 판정과 JPEG 인코딩을 한 번에 처리합니다.
- 중간에 조건을 벗어난 frame이 나오면 모아 둔 것을 버리고 처음부터 다시 담습니다. liveness가 연속 frame을 전제로 하기 때문입니다.
- 앨범 저장 시 판정 요약을 MediaStore `DESCRIPTION`에 기록합니다. Android 10 미만은 저장 직전에 `WRITE_EXTERNAL_STORAGE`를 요청합니다.
- 앨범 기준 사진은 EXIF 방향을 반영해 최대 2048px로 정규화한 뒤 `DetectFaceInSingleImage()`로 검출합니다. crop 계산은 AAR의 `ALCImageUtil.croppedFace()`와 같습니다.
- 특징 vector는 생체정보이므로 화면 상태나 log에 싣지 않습니다. ViewModel 내부에만 두고 화면에는 비교 결과 `FaceMatch`만 내보냅니다.

### 검사 preset과 판정식

`FaceValidationRules`의 값과 `FaceValidationEvaluator`의 계산식은 `ALCFaceValidationConfig.setByType`, `ALCFaceValidation.extractFaceStatus`, `ALCFaceSDK.check*`를 그대로 옮겼습니다. 모든 기준값은 `0`이면 그 검사를 하지 않습니다.

| 항목 | GENERAL | FINANCE | ENTRANCE |
|---|---|---|---|
| `pitchMin` / `pitchMax` | -20 / 20 | -10 / 20 | -10 / 20 |
| `yawMax` | 20 | 10 | 20 |
| `rollMax` | 10 | 10 | 20 |
| `faceWidthMinRate` | 0.1 | 0.4 | 0 (미사용) |
| `faceWidthMaxRate` | 0.6 | 0.6 | 0.6 |
| `faceHeightMaxRate` | 0.6 | 0.44 | 0 (미사용) |
| `facePositionWidthRate` / `HeightRate` | 5 / 5 | 15 / 25 | 0 / 0 (미사용) |

Lite sample의 촬영 화면은 `FINANCE`를 씁니다. `isValidSizeMax`는 `ALCFaceValidation`을 따라 **높이 검사 `||` 폭 검사**로 계산하므로, 높이와 폭을 모두 초과해야 "너무 가까움"입니다. 더 엄격하게 하려면 `FaceValidationEvaluator.evaluate`의 해당 줄을 `&&`로 바꿉니다.

### 얼굴 비교와 liveness 기준

- 얼굴 비교는 `FeatureExtension.ExtractFeature`로 512차원 vector를 뽑아 `ComputeDistance`로 거리를 잽니다. **거리는 작을수록 같은 사람**이라 다른 threshold와 부등호가 반대이므로 별도 타입 `FaceMatch`로 노출합니다.
- `PolicyConfig.faceMatchThreshold` 기본값 `0.3338f`는 wrapper의 얼굴 대 얼굴 1:1 기준(`ALCFaceAuth.FACE_MATCHING_THRESHOLD`)입니다. 신분증 사진처럼 화질이 다른 입력은 wrapper가 `0.26f`(`ALCIDAuth.FACE_MATCHING_DISTANCE`)를 씁니다.
- 함께 표시하는 확률은 wrapper `extractConfidence`와 같은 식의 표시용 값이며, 판정은 거리와 threshold로만 합니다. wrapper가 쓰는 Apache commons-math 대신 정규분포 누적함수를 직접 두고 `FaceMatchConfidenceTest`로 검증합니다.
- 실장비(UBio-X Face Premium) 실측: 같은 얼굴 거리 `-1.2e-7`(확률 100%), 다른 사람 `0.5581`(확률 1.7%).
- 서버 `/compare`의 `similarity_confidence`는 클수록 같은 사람이며 model도 다르므로 두 수치를 직접 비교하면 안 됩니다.
- `PolicyConfig.livenessThreshold`(`0.8808f`)는 Client Mode 전용입니다. Server Mode는 응답의 `threshold_info.auto_approve.min`과 `is_live`를 그대로 따릅니다.
- `CheckLivenessFromBGRImage`는 4 frame이 쌓여야 유효하므로 그 전까지 `LivenessCheck.check`는 `null`입니다.
- 마스크는 "threshold보다 낮으면 착용"으로 방향이 반대라 별도 타입 `MaskCheck.isMasked`로 노출합니다.
- threshold는 model 버전에 종속적입니다. 이 sample은 model을 asset에 동봉하므로 model 교체 시 값을 직접 갱신해야 합니다.

## Server 연동

`app/server`는 Face Server의 multipart API를 감쌉니다. 응답 DTO의 JSON key와 실패 문구는 Lite sample(`FaceSDKLite-CS-Kotlin 2.0.9`)의 `RetrofitService`, `Constants`와 같습니다.

| API | multipart part |
|---|---|
| `POST /compare` | `image_a`, `image_b`, `image_a_validate=N`, `image_b_validate=Y` |
| `POST /liveness/multiframe/v2` | `images`(zip), `frame_counts`, `filename_extension=jpg` |

```kotlin
val config = FaceServerConfig(baseUrl = FaceServerContract.DEFAULT_BASE_URL)

when (val result = serverRepository.compare(config, referenceFaceJpeg, capturedFaceJpeg)) {
    is ServerResult.Success -> result.value.isMatch // match_result == 1
    is ServerResult.Failure -> show(result.error.message)
}
```

- 서버는 실패도 HTTP 200으로 내려주고 `return_msg.return_code`로 구분합니다. `FaceServerRepository`는 HTTP status와 `return_code`(`SUCC-0000`)를 모두 확인한 뒤에만 `Success`를 반환합니다.
- Server URL을 비워 두면 `FaceServerContract.DEFAULT_BASE_URL`(staging)을 씁니다. 운영 주소는 설정 화면에서 입력합니다.
- 암호화 경로(`encrypt_mode`)는 범위 밖입니다. 적용하려면 파트 이름을 바꾸고 body를 `AES256` Base64 문자열로 바꾼 뒤 `encrypt_mode=true`를 추가합니다.
- `http://` endpoint는 Android 9 이상에서 network security config가 필요합니다.
- R8 full mode가 `Response<T>`에만 등장하는 DTO를 지우지 않도록 `verifyReleaseJsonKeys` task가 release APK의 dex에 JSON key가 남았는지 검사합니다.

## 설정

| 항목 | 내용 |
|---|---|
| 검사 preset | `DISABLED`, `GENERAL`, `FINANCE`, `ENTRANCE`, `CUSTOM`. "이 값으로 CUSTOM 편집"은 현재 preset 값을 복사해 `CUSTOM`으로 전환 |
| CUSTOM 값 | pitch min/max, yaw/roll max, 얼굴 width/height 비율, 중앙 허용률. `SdkConfigValidator`가 범위 검사. `0`이면 그 검사만 끔 |
| 판정 threshold | `faceQualityThreshold`, `antispoofingFaceQualityThreshold`, `livenessThreshold`, `faceMaskThreshold`, `landmarkThreshold` |
| 수집할 원본 frame 수 | 1~20, 기본 4 |
| 방향 보정 | 보정 초기화 후 자동 보정 |
| Server | Base URL |
| SDK 상태 | SDK 상태, 라이선스 만료일, COUNTER 활성화 상태(방금 활성화했으면 남은 횟수). 진단 정보는 접힘 |

```kotlin
val customPolicy = PolicyConfig(
    validationProfile = ValidationProfile.CUSTOM,
    customValidationRules = GENERAL_VALIDATION_RULES.copy(
        yawMax = 15f,
        faceWidthMinRate = 0.25f,
    ),
)
```

threshold 조정값은 검증 목적으로만 쓰고, 운영값은 model과 함께 관리합니다. "SDK 기본값으로 되돌리기"는 preset과 threshold를 모두 `PolicyConfig()` 기본값으로 돌립니다.

## Guide 명칭 매핑

이름은 *Alchera FaceSDK Developer Guide v1.16.4*(FaceSDK Guide)와 *Alchera Face Trust Lite Android Developer Guide v1.3.1*(Lite Guide)를 그대로 따릅니다. 충돌하면 SDK를 직접 호출하는 쪽(FaceSDK Guide)을 우선합니다. 판단이 갈리는 항목은 `AlcheraFaceSDK.jar`의 `javap` 결과와 `AlcheraFaceSDKPro` AAR source를 근거로 삼았습니다.

| Sample | FaceSDK Guide API |
|---|---|
| `FaceEngine.initialize` | `FaceSDK.Initialize(String)` + extension `Enable(boolean)` |
| `FaceEngine.detectFaceInContinuousImage(FaceFrame)` | `FaceSDK.DetectFaceInContinuousImage(InputImage)` |
| `FaceEngine.reconfigure(SdkConfig)` | `SetMaxDetectableCount` / `SetDetectableSize` / `SetDetectingInterval` + 부족한 extension `Enable` |
| `FaceEngine.detectFaceInSingleImage(ByteArray, FaceCropSpec)` | `FaceSDK.DetectFaceInSingleImage(InputImage)` |
| `FaceEngine.probeFaces(FaceFrame)` | `FaceSDK.DetectFaceInSingleImage(InputImage)` (방향 보정 전용) |
| `FaceEngine.resetTrackState` | `FaceSDK.ResetTrackState()` + `AntispoofingExtension.ResetInputBGRLivenessChecker()` |
| `FaceEngine.deinitialize` | `FaceSDK.Deinitialize()` |
| `SdkExtension.FEATURE / ATTRIBUTE / ANTISPOOFING` | `GetFeatureExtension` / `GetAttributeExtension` / `GetAntispoofingExtension` |
| `DetectionConfig.maxDetectableCount` | `SetMaxDetectableCount(int)` |
| `DetectionConfig.minDetectableSize` / `maxDetectableSize` | `SetDetectableSize(float, float)` |
| `DetectionConfig.detectingInterval` | `SetDetectingInterval(int)` |
| `DetectedFace.id` / `box` / `pose` | `Face.id` / `Face.box` / `Face.pose` |
| `FacePose.yawDegree` / `pitchDegree` / `rollDegree` | `Pose.yaw_degree` / `pitch_degree` / `roll_degree` |
| `DetectionReport.faceQuality` | `FeatureExtension.EstimateFaceQuality` (0~100) |
| `DetectionReport.antispoofingFaceQuality` | `AntispoofingExtension.EstimateFaceQualityFromBGRImage` (0.0~1.0) |
| `DetectionReport.landmark` | `FaceSDK.ComputeLandmarkConfidence` |
| `DetectionReport.mask` | `AttributeExtension.CheckMask` |
| `DetectionReport.liveness` | `AntispoofingExtension.CheckLivenessFromBGRImage` |
| `FaceSdkError` | `com.alcherainc.facesdk.error.Error` |

| Sample | `ALCFaceSDK` / Lite sample |
|---|---|
| `FaceEngine.initialize` | `startSDK()` → `installModel()` |
| `EngineObserver` / `EngineResult` | `setSDKInstallCallBack { result -> }` |
| `EngineInfo.licenseExpireDate` | `getLicenseExpireDate()` |
| `FaceEngine.deinitialize` | `deInitialize()` |
| `AndroidFaceEngine.warmup` | `checkModelValidation()` |
| `ValidationProfile` | `ALCFaceValidationConfig`의 `DISABLE` / `GENERAL` / `FINANCE` / `ENTERANCE` |
| `FaceValidationRules` | `ALCFaceValidationConfig`의 `VALID_*` |
| `FaceValidationInfo` | `ALCFaceValidationInfo` |
| `FaceResultCode` | `ALCFaceResult` |
| `FaceResultEvaluator.evaluate` | `VerifyFaceFragment.extractDetectionResult` |
| `FaceResultEvaluator.guideMessage` | `VerifyFaceFragment.faceDetectionResultToString` |
| `PolicyConfig`의 threshold | `ALCFaceSDK`의 `livenessThreshold`, `imageQualityThreshold`, `antispoofingFaceQualityThreshold`, `maskThreshold`, `landmarkThreshold` |

`FaceResultCode`는 `ALCFaceResult`의 값을 모두 유지하지만 실제로 반환하는 값은 부분집합입니다. 나머지(`ERR_OCCLUDED`, `ERR_EYE_CLOSED`, `ERR_MULTIPLE_FACES` 등)는 기능을 추가할 때 이름을 새로 만들지 않도록 남겨 두었습니다.

Guide 표기가 어긋나는 부분:

- FaceSDK Guide Java 절의 `Deinitilaize()`는 오타이며 실제 JAR의 `Deinitialize()`를 씁니다.
- Lite Guide의 두 표는 pitch over/under 설명이 서로 반대입니다. `ALCFaceResult` 주석과 Lite sample 안내 문구가 일치하는 쪽을 따릅니다. `pitchDegree`가 커질수록 고개를 숙인 상태이고 `isValidPitchOver`는 `pitchDegree < pitchMax`입니다.

## 테스트

```bash
# JVM unit test (기기 불필요)
./gradlew :engine-core:test :app:testDebugUnitTest

# 정적 검사
./gradlew :app:lintDebug
```

| 대상 | 테스트 |
|---|---|
| 판정·검사 계산 | `FaceValidationEvaluatorTest`, `FaceResultEvaluatorTest`, `InferenceStagesTest`, `SdkConfigValidatorTest` |
| 회전·frame | `FrameOrientationTest`, `OrientationCalibratorTest`, `Nv21PlaneCopyTest` |
| 얼굴 비교 | `FaceMatchConfidenceTest`, `ClientAuthenticationTest` |
| 결과 화면 | `ResultSummaryTest`, `CapturedImageCompositionTest` |
| 서버 | `FaceServerRepositoryTest` (`MockWebServer`) |
| 라이선스·model | `LicenseFilesTest`, `CounterRecoveryTest`, `ModelAssetsTest`, `FaceSdkErrorTest` |
| 화면 크기 (instrumented) | `LayoutStressTest` — 320×640, 640×360 × fontScale 2.0 |
| SDK 실호출 (instrumented) | `FaceCompareInstrumentedTest` |

`ModelAssetsTest`는 `assets/bin`이 비었거나, 하위 폴더가 있거나, `license.cer`·`1`이 없으면 실패합니다. 이 test는 assets를 Gradle input으로 선언해 파일만 바뀌어도 다시 실행됩니다.

> **instrumented test는 활성화된 기기에서 돌리지 마세요.** `connectedAndroidTest`는 끝날 때 앱을 uninstall하므로 `2`가 지워지고, 다음 실행에서 사용 가능 횟수가 1회 차감됩니다. 에뮬레이터나 활성화하지 않은 시험 기기에서만 실행합니다.

```bash
ANDROID_SERIAL=emulator-5554 ./gradlew :app:connectedDebugAndroidTest
```

## 문제 해결

### 오류 코드별 조치

| 표시 | 원인 | 조치 |
|---|---|---|
| `FaceSDK 배포 파일이 없습니다` (build) | `app/lib` 또는 `assets/bin` 누락 | [배포물 배치](#2-배포물-배치)의 경로 확인 |
| `MODEL_NOT_FOUND` | `assets/bin`이 비었거나 저장 공간 부족 | 배포본 `bin` 확인, 저장 공간 확보 |
| `CUSTOMER_AUTH_FAILED` · `DEVICE_ACTIVATION` | 키 없음, USB 권한 거부, PIN 취소 | 키 연결 후 앱 재시작. 차감 전이면 횟수 유지 |
| `CUSTOMER_AUTH_FAILED` · `CORE_INITIALIZE` | `2`와 라이선스 불일치, 다른 기기 정보 | 화면 안내대로 앱 데이터 삭제 후 재활성화(횟수 1회 차감) |
| `LicenseExpired` | 라이선스 기간 만료 | 재발급. 데이터 삭제로는 풀리지 않음 |
| 추론 중 `CanNotReadModel` | 필요한 model이 `assets/bin`에 없음 | 아래 참고 |

### 얼굴이 검출되지 않을 때

```bash
adb logcat -s FaceSdkSample                        # 요약 log(1초에 한 줄)
adb shell setprop log.tag.FaceSdkSample VERBOSE    # frame 단위 상세 log
```

```
arrived=30 analyzed=12 face=0 drop.busy=18 infer=71ms fps=12.0 input=1280x720 view=270 sdk=0 base=270 user=90 mirror=true result=ERR_NO_FACE
infer=1707ms [input=9 detect=131 landmark=28 mask=24 quality=812 fasQuality=298 liveness=405]
```

대괄호 안은 추론 한 번을 SDK 호출 단위로 나눈 평균입니다. `input`은 `GetInputImageFromNV21Buffer`, `detect`는 `DetectFaceInContinuousImage`이고 나머지는 extension 호출입니다. 탈락이 확정되면 남은 단계를 호출하지 않으므로(싼 단계부터, 순서는 `FaceResultEvaluator`가 정함) 자세를 잡는 동안의 frame은 200ms 안팎으로 끝납니다.

| 증상 | 보이는 값 | 원인 |
|---|---|---|
| `첫 analyzer frame` log가 없음 | - | CameraX analyzer 미동작. `camera bound` log와 권한 확인 |
| `arrived`만 늘고 `analyzed=0` | `drop.notReady` | engine이 READY가 아님. `init 실패` log 확인 |
| `analyzed`가 `arrived`보다 크게 작음 | `drop.busy` | 추론이 camera fps를 못 따라감. 해상도/extension 축소 |
| `analyzed`는 도는데 `face=0` | `input=WxH view=D sdk=D` | 영상 방향이 틀렸거나 해상도가 낮음. 방향 보정 초기화 후 `input`이 1280x720인지 확인 |
| 얼굴은 잡히는데 통과가 안 됨 | `result=`, `validation=` | 판정 단계에서 걸림. 상세 log의 `validation=`이 실패 항목을 나열 |
| 얼굴이 잡히면 `infer=` 급등 | `[...]` 단계 분해 | 가장 큰 단계의 extension을 끄고 다시 측정 |

방향 문제는 `GetInputImageFromNV21Buffer` log로 봅니다.

```
GetInputImageFromNV21Buffer nv21 640x480 direction=3 mirrored=true -> InputImage 480x640
```

`direction`은 `rotationDegrees / 90`이고 SDK는 그만큼 시계 방향으로 돌린 뒤 검출합니다. `InputImage`의 폭·높이가 사람이 서 있는 방향과 맞아야 검출됩니다. debug build는 같은 지표를 촬영 화면 하단에도 표시하므로, adb를 붙이기 어려운 장비에서도 구간을 구분할 수 있습니다.

### 추론 단계의 `CanNotReadModel`

`Initialize`는 성공했는데 추론에서 "모델 파일을 읽는데 실패하였음"이 나오면 필요한 model이 `assets/bin`에 없었을 수 있습니다. 초기화 log에 설치된 파일 목록이 남습니다.

```
model 준비 완료 apk=1-1790829516166 reused=true licenseUpdated=[] dir=/data/... files=41 [.installed-apk,1,1.1n,...]
```

파일을 넣고 다시 빌드·설치하면 다음 실행에서 model directory가 통째로 교체됩니다.

## 용량

2026-08-12 로컬 산출물과 실장비(UBio-X Face Premium, Android 11 / API 30, arm64-v8a) 실측입니다.

| release APK 구성 | 크기 | 비중 |
|---|---:|---:|
| `assets/bin` (model 40개 + license) | 45.7MB | 70% |
| `lib/*.so` (FaceSDK native) | 15.9MB | 24% |
| `classes.dex` (sample code 전체) | 3.2MB | 5% |
| 그 외 resource | 0.6MB | 1% |
| **arm64 release APK (압축 후)** | **52.8MB** | |

**APK의 94%가 고객사 SDK binary와 model입니다.** R8, resource shrink, ABI split은 이미 적용되어 있습니다.

| 설치 후 위치 | 크기 | 이유 |
|---|---:|---|
| `base.apk` | 52.8MB | 설치된 APK |
| `.../lib/arm64` | 16MB | `useLegacyPackaging = true`라 `.so`를 APK 밖으로 풀어 둠 |
| `files/facesdk/models` | 53MB | `Initialize(String)`이 file path만 받아 assets에서 복사 |
| **합계** | **약 122MB** | APK의 약 2.3배 |

- **`.so` 중복 16MB**: `useLegacyPackaging = false`면 OS가 APK 안의 `.so`를 그대로 mmap합니다. API 23부터라 `minSdk`를 23으로 올려야 하며, 바꾼 뒤 native library가 `System.loadLibrary`로만 열리는지 실장비에서 확인해야 합니다.
- **model 중복 53MB**: SDK가 file path만 받으므로 복사는 없앨 수 없습니다. provisioning 단계에서 단말에 직접 넣으면 줄지만 "APK 하나만 설치하면 동작"하는 편의가 사라집니다.

## 호환성

### 기존 AAR Sample 대비

| Before | After |
|---|---|
| AAR가 SDK와 integration policy를 함께 은닉 | JAR/JNI adapter와 policy를 source로 노출 |
| Activity 중심 초기화/종료 | `FaceEngine`의 명시적 lifecycle |
| 설정 변경 시 적용 시점이 불명확 | immutable initialization snapshot |
| AAR 내부 validation preset | preset 공개 + `CUSTOM` 숫자 입력 |
| SDK/서버 개념이 sample 고유 이름으로 감춰짐 | Guide의 함수·타입 이름을 그대로 사용 |
| Initialize/Warm-up을 사용자가 직접 선택 | 시작 시 자동 실행 |
| model copy/version 관계가 불명확 | APK 설치 시각 receipt, staging 후 전환 |
| UI thread와 native 호출 결합 가능 | ViewModel coroutine + native call serialization |
| 오류 문자열 위주 | stage/code/native error가 포함된 typed error |

### 하위 호환성 영향

- 기존 `FaceSdkPro.aar` public API는 바꾸지 않습니다. 기존 고객은 AAR 경로를 계속 쓸 수 있습니다.
- 새 contract는 AAR API와 binary/source compatible하지 않습니다. 마이그레이션 시 import, 초기화, frame 입력, 종료 코드를 바꿔야 합니다.
- 이전 draft의 이름 변경: `FaceFeature`→`SdkExtension`, `SdkConfig.enabledFeatures`→`enabledExtensions`, `detectFace`→`detectFaceInContinuousImage(FaceFrame)`, `cropFace`→`detectFaceInSingleImage(ByteArray, FaceCropSpec)`, `DetectedFace.trackingId`→`id`.
- camera frame 검출은 `DetectFaceInContinuousImage`(추적 사용)를 씁니다. 추적 ID가 바뀌면 다른 사람으로 보고 liveness frame buffer를 비웁니다. 기준 사진과 방향 자동 보정은 `DetectFaceInSingleImage`를 씁니다.
- `detection.detectingInterval`(기본 `1`)은 새 얼굴을 찾는 간격입니다. 올리면 추론이 줄지만 그 frame 수만큼 새 얼굴 인식이 늦어집니다.
- 얼굴 검출은 확장이 아니므로 `SdkExtension`에서 제외했고, 필수 확장은 `ATTRIBUTE` 하나입니다.
- `DetectionReport`의 float 필드는 `ThresholdCheck`/`MaskCheck`/`LivenessCheck`로 대체되었습니다.
- 이 Compose sample은 minSdk 21입니다. API 16~20은 별도 View UI module이 필요하지만 `engine-core`는 재사용할 수 있습니다.
- `SdkConfig`, `FaceEngine`, `EngineErrorCode`를 공개 API로 확정하기 전 semantic versioning과 deprecation 정책 검토가 필요합니다.
- CameraX 1.5.0은 `camera-view`에서 minSdk 23을 요구하므로 1.4.2를 씁니다.

### Compose 선택

canonical UI는 Compose로 유지합니다. Compose 자체가 inference 성능을 개선하지는 않으므로 Release build, Baseline Profile, 실장비 Macrobenchmark를 별도로 적용해야 합니다. XML 수요가 확인되면 같은 `engine-core`를 쓰는 얇은 View sample만 추가합니다.

## 보안과 저장소 정책

저장소에는 **누구나 봐도 되는 sample source만** 둡니다. 규칙은 [`.gitignore`](.gitignore)에 있으며, 어떤 줄이 막는지는 `git check-ignore -v <path>`로 확인합니다.

| 분류 | 제외 대상 | 이유 |
|---|---|---|
| 고객사 배포물 | `app/lib/`, `app/src/main/assets/bin/`, 경로 밖의 `*.so` `*.jar` `*.aar` `*.cer` 등 | SDK binary·model·라이선스는 계약 대상 배포물. 정해진 경로 밖에 복사돼도 확장자로 한 번 더 막음 (`gradle-wrapper.jar`만 예외) |
| 배포 묶음 | `*.zip` `*.7z` `*.tar.gz` 등 | SDK release·고객 전달본 압축 파일 |
| 서명·비밀값 | `*.jks` `*.keystore` `.env*` `local.properties` 등 | 서명 키가 새면 앱 위조가 가능하고, 서명이 바뀌면 COUNTER 재활성화가 필요 |
| AI 도구 | `.claude/` `CLAUDE.md` `.codex/` `AGENTS.md` `.cursor/` `.gemini/` 등 | 대화·메모에 내부 경로, 기기 정보, 고객 정보가 섞이기 쉬움 |
| 기기 데이터 | `captures/` `*.hprof` `*.log` `logcat*.txt` `**/facesdk/models/` | 촬영 frame은 생체정보, 활성화 파일 `2`와 log에는 device_id가 들어감 |
| 빌드·IDE·OS | `build/` `.gradle/` `.kotlin/` `*.apk` `.idea/` `.DS_Store` 등 | 재생성 가능 |

코드에서 지키는 규칙:

- 얼굴 특징 vector와 PIN은 화면 상태·log에 남기지 않습니다.
- 촬영 이미지는 사용자가 "앨범에 저장"을 눌렀을 때만 기기에 남습니다.
- 이미 커밋된 파일은 `.gitignore`로 지워지지 않습니다. 배포물을 실수로 커밋했다면 history에서 제거해야 합니다.

## 알려진 이슈와 실장비 체크리스트

### 알려진 이슈

- **손상된 활성화 파일 `2`로 앱이 종료됨**: `2`가 짧거나 형식이 깨져 있으면 `Initialize`가 Java 예외 없이 native에서 종료됩니다(`LicenseManager::CheckCounter → SEEDDecryptor::DecryptBlocks`, SIGSEGV). SDK 쪽 수정이 필요합니다. 그동안은 앱 데이터를 삭제하고 재활성화합니다.
- APK를 새로 설치할 때마다 `assets/bin` 전체(약 47MB)를 다시 복사합니다. 첫 실행 시간이 그만큼 늘어나며, 저사양 장비에서의 소요 시간은 아직 측정하지 않았습니다.

### 실장비 체크리스트

- [ ] 첫 활성화(키 연결·PIN·차감)와 재실행 시 키 없이 시작
- [ ] 라이선스 재배포 후 같은 라이선스 통과 / 다른 라이선스 재활성화 안내
- [ ] 가로 화면 촬영 배치, 결과 화면 요약·자세히 보기
- [ ] cold/warm process의 단계별 초기화 시간
- [ ] `WarmupMode`별 첫 inference latency, steady-state FPS, CPU/RAM/thermal
- [ ] 전면 camera rotation/mirror, vendor별 YUV row/pixel stride
- [ ] background/foreground, camera disconnect, 권한 거부, storage 부족
- [ ] model/license 손상, native library load 실패
- [ ] Release/R8 APK 기능별 결과, 장시간 반복 후 native memory
- [ ] 실제 Face Server의 `/compare`, `/liveness/multiframe/v2` 응답과 `return_code` 처리
- [ ] 고객사 Server endpoint, 인증, timeout/retry, 개인정보 전송 정책

Server 연동은 Lite sample의 요청 형식을 옮기고 `MockWebServer` 단위 테스트로만 확인했습니다.

## 기여

1. clone 후 한 번 hook을 설치합니다. 브랜치 이름의 Jira 키를 커밋 제목에 붙입니다.
   ```bash
   sh tools/git-hooks/install.sh
   ```
2. 수정 위치, 지켜야 할 SDK 규칙, 이름 규칙, 완료 전 검증 절차는 [DEVELOPMENT_GUIDE.md](DEVELOPMENT_GUIDE.md)를 따릅니다.
3. 커밋 전에 unit test와 lint를 돌리고, `git status --ignored`로 배포물이 섞이지 않았는지 확인합니다.

| 규칙 | 예 |
|---|---|
| 브랜치 | `Feature/02-FASMH-84-facesdk-bgr14.4-IoT-20260812` |
| 커밋 | `FASMH-84 결과 화면이 서버의 얼굴 비교를 감추고 있던 것을 고침` (키는 hook이 붙임) |
| PR 제목 | `FASMH-84: Client Mode 얼굴 비교 추가와 제품화 정비` |

## 라이선스

이 sample은 Alchera 고객사 통합 지원용이며 공개 오픈소스가 아닙니다. FaceSDK, model, COUNTER 라이선스 파일의 사용 조건은 고객사 계약을 따릅니다.
