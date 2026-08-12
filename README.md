# FaceSDK Android Test

IoT·전용 Android 장비에서 FaceSDK를 `.aar` 없이 직접 통합하고, 초기화 비용과 실행 구성을 관찰할 수 있는 Kotlin/Jetpack Compose reference sample입니다.

후속 개발 시에는 [개발 가이드](DEVELOPMENT_GUIDE.md)의 구조별 수정 위치, SDK lifecycle 규칙, 검증 checklist를 함께 확인합니다.

사용자 흐름은 기존 Sample을 기준으로 다음처럼 구성합니다.

```text
시작 → 앨범에서 기준 사진 선택 → Client/Server Mode 선택
    → 원형 가이드 기반 촬영 → 검출/Liveness 결과
```

`Client Mode`는 `FeatureExtension`·`AntispoofingExtension`까지 Enable해 단말에서 품질, liveness, 그리고 기준 사진과의 동일인 여부까지 판정합니다. `Server Mode`는 `AttributeExtension`만 Enable하고 `POST /compare`·`POST /liveness/multiframe/v2`로 Face Server에 판정을 요청합니다. Server URL을 비워두면 기본 주소 `https://stg-face.useb.co.kr/`를 사용하며, 암호화(`encrypt_mode`) 경로는 이 sample의 범위가 아닙니다.

촬영 화면은 장비마다 다른 화면 비율에 대응하기 위해 `PreviewView`를 남는 영역 전체에 채우고 `FILL_CENTER`로 중앙을 잘라 표시합니다. 고정 비율을 강제하면 세로로 긴 화면에서 preview가 영역을 넘어가 상단 UI를 덮고 좌우에 흰 여백이 남습니다. 원형 가이드는 화면의 짧은 변을 기준으로 크기를 계산하므로 해상도와 무관하게 유지됩니다. 다만 통과 판정은 preview가 아니라 `ImageAnalysis` frame 좌표로 수행하므로, 화면에서 잘려 보이는 영역도 검출 대상에는 포함됩니다.

### 촬영 화면의 안내 문구와 수치

촬영 화면은 "지금 무엇이 막고 있는지"와 "그 값이 기준에 얼마나 모자란지"를 서로 다른 위치에 나눠서 표시합니다.

- **가이드 원 위쪽 배너**: `FaceResultCode`(= `ALCFaceResult`)와 대응하는 안내 문구를 함께 보여줍니다. 얼굴을 보면서 시선을 화면 아래로 옮기지 않아도 어느 판정에서 걸렸는지 바로 확인할 수 있게 하려는 것입니다. `OK`가 아니면 error 색으로 바뀌고, camera 자체가 실패한 경우에는 CameraX 오류 문구가 우선합니다.
- **화면 하단 패널**: 판정에 쓰인 수치를 `실측값 / 기준값 · 판정` 형태로 나열합니다. `Face quality`, `FAS quality`, `Landmark`, `Mask`, `Liveness`는 threshold와, `Pose`·`Size rate`·`Center offset`은 `FaceValidationRules`와 비교한 값입니다. 표시 항목은 Enable한 extension 수에 따라 늘어나므로 높이 상한을 두고 스크롤합니다.

`Size rate`와 `Center offset`은 `FaceValidationResult.measurement`(`FaceValidationMeasurement`)에서 가져옵니다. `FaceValidationInfo`는 통과 여부만 담고 있어 "sizeMin 실패"는 알 수 있어도 기준값을 얼마나 올리고 내려야 하는지는 알 수 없기 때문에, 판정에 실제로 쓴 비율과 중앙 거리(px), 허용 오차(px)를 함께 반환합니다. 허용 오차가 `off`면 그 축의 중앙 정렬 검사를 하지 않는다는 뜻입니다(`facePositionWidthRate == 0`).

`Pipeline` 줄(engine 상태, 회전 각도, 누적 frame 수, 추론 실패 수, 추론 시간)은 debug build에서만 보입니다. 같은 값이 logcat에도 남습니다. [얼굴이 검출되지 않을 때 확인하는 log](#얼굴이-검출되지-않을-때-확인하는-log)를 참고합니다.

### 분석 frame 해상도

`ImageAnalysis`는 기본값이 640x480(4:3)입니다. 이 크기로는 얼굴이 화면에서 작게 잡혀 검출이 불안정하고, 16:9 preview와 화각도 어긋납니다. 그래서 `Preview`와 `ImageAnalysis` 모두에 같은 `ResolutionSelector`를 적용해 16:9 / 1280x720을 요청합니다.

`ResolutionSelector`의 크기는 camera sensor 좌표(대부분 가로 방향) 기준이라 코드에는 `Size(1280, 720)`으로 적습니다. 세로로 세운 장비에서는 `ImageProxy`가 1280x720 buffer와 `rotationDegrees=270`을 함께 내려 주고, 그 값이 `GetInputImageFromNV21Buffer`의 `direction`이 되어 SDK 안에서 720x1280 `InputImage`로 회전됩니다.

장비가 요청한 크기를 지원하지 않으면 16:9 중 가장 가까운 크기로 내려갑니다. 실제로 선택된 값은 bind 직후 `analysisResolution` log에 남습니다. 해상도를 올리면 frame당 NV21 복사량도 함께 늘어나므로, 추론이 camera fps를 못 따라가는지 `drop.busy` 값으로 확인해야 합니다.

### 화면 방향 보정

CameraX가 알려주는 `ImageProxy.imageInfo.rotationDegrees`는 sensor 장착 각도와 display 회전으로 계산되는데, IoT 장비는 이 값이 실제 화면 방향과 어긋나 영상이 눕거나 뒤집혀 보이는 경우가 있습니다.

#### 하나의 회전 모델

화면과 SDK가 각자 각도를 계산하면 반드시 어긋납니다. 회전과 좌우반전은 순서를 바꿀 수 없는데(`R(t)∘M == M∘R(-t)`), 두 경로의 적용 순서가 다르기 때문입니다.

| 경로 | 순서 |
|---|---|
| SDK (`GetInputImageFromNV21Buffer`) | `direction`으로 회전한 뒤 `flipHorizontal` |
| 화면 (`PreviewView` + `graphicsLayer`) | `PreviewView`가 먼저 반전한 영상 위에 회전 |

같은 각도를 두 경로에 그대로 넣으면 90도에서 정확히 180도가 어긋납니다. "화면은 정면인데 저장된 이미지는 270도로 잡혀 있다"는 증상이 이것입니다.

그래서 각도 계산을 `engine-core`의 `FrameOrientation` 한 곳으로 모았습니다.

- `baseRotationDegrees`: `ImageProxy.imageInfo.rotationDegrees`
- `userRotationDegrees`: 자동 보정 또는 `↻` 버튼이 정한 보정각
- `sdkRotationDegrees` = base + user → `GetInputImageFromNV21Buffer`의 `direction`
- `viewRotationDegrees` = 전면 camera일 때 `-user` → `graphicsLayer { rotationZ }`

`FrameOrientationTest`가 회전·반전 합성을 그대로 재현해, 모든 base/user 조합에서 두 경로의 최종 방향이 같은지 검증합니다.

이 모델은 `Preview`와 `ImageAnalysis`의 `targetRotation`이 항상 같다는 전제 위에 있습니다. `CameraSession`이 `DisplayManager.DisplayListener`로 두 use case를 함께 갱신해 이 불변식을 지킵니다.

#### 자동 보정

촬영 화면에 들어갈 때 저장된 보정값이 없으면 자동 보정을 실행합니다. 같은 NV21 buffer를 0/90/180/270 네 방향으로 `FaceEngine.probeFaces()`에 넣고, 얼굴이 검출된 횟수가 가장 많은 방향을 고릅니다(동점이면 얼굴 box가 큰 쪽). 얼굴 검출기는 누운 얼굴에 거의 반응하지 않으므로 이 신호만으로 방향이 갈립니다.

- 한 후보가 5회 검출되면 즉시 확정하고, 30 frame 안에 아무 후보도 검출하지 못하면 실패로 보고 `↻` 버튼을 안내합니다.
- `probeFaces()`는 검출까지만 하고 landmark/mask/quality/liveness는 계산하지 않습니다. 보정 중에는 frame당 추론이 4배지만 몇 초로 끝납니다.
- 보정 중에는 상단 배너에 진행 상황만 띄웁니다. 방향이 정해지기 전의 `ERR_NO_FACE`는 사용자가 고칠 수 있는 문제가 아니기 때문입니다.

확정된 보정각은 `DeviceSettingsStore`가 `SharedPreferences`에 저장해 재시작 후에도 유지합니다. 설정 화면의 "보정 초기화 후 자동 보정"을 누르면 저장값을 지우고 다시 탐색합니다.

`↻` 버튼은 수동 보정으로 남아 있고, 누르면 자동 보정 결과를 덮어쓰고 그 값을 저장합니다. 각도를 바꾸면 입력 영상의 방향이 달라지므로 `ResetTrackState()`와 촬영 진행 상황(모아 둔 liveness frame 포함)을 함께 초기화합니다.

### frame 변환 비용

`Nv21FrameConverter`가 `ImageProxy`를 NV21 buffer로 복사합니다. 저사양 장비에서 추론이 camera fps를 따라가게 하려면 이 경로의 비용이 중요합니다.

- **행 단위 벌크 복사**: 픽셀마다 `ByteBuffer.get(index)`를 부르면 1280x720 한 장에 약 138만 번의 buffer 접근이 생깁니다. 행마다 한 번씩 읽어 `ByteArray` 위에서 흩뿌리면 접근 횟수가 행 수만큼으로 줄어듭니다. 행 안에서 픽셀이 연속이면 곧바로 목적지에 넣고, plane 전체가 연속이면 복사 한 번으로 끝냅니다.
- **buffer 재사용**: frame마다 1.38MB를 새로 할당하면 30fps에서 초당 40MB가 넘어 GC가 추론을 밀어냅니다. converter가 목적지 buffer 2장을 번갈아 씁니다. 동시에 처리하는 frame은 `inferenceBusy`가 한 장으로 제한하므로 1장으로도 충분하지만, 그 전제가 깨져도 영상이 깨지지 않도록 2장을 둡니다.

`Nv21PlaneCopyTest`가 여러 `rowStride`/`pixelStride`/crop 조합에서 벌크 경로의 결과가 픽셀 단위 복사와 byte 단위로 같은지 확인합니다.

### 촬영 1회에 수집하는 이미지

촬영 한 번에 원본 N장과 compare 2장, 합쳐서 N+2장을 남깁니다. Client/Server 어느 mode에서도 같습니다.

| 파일 | 장수 | 내용 |
|---|---|---|
| `..._liveness1` ~ `_livenessN` | N | 조건을 만족한 촬영 frame의 원본 전체 화면. Server Mode에서 liveness zip으로 전송 |
| `..._compare_image_b_livenessN` | 1 | **원본 마지막 장**을 margin `0.33` / width `200`으로 `croppedFace`한 것. `/compare`의 `image_b` |
| `..._compare_image_a_reference` | 1 | 앨범에서 고른 기준 사진을 margin `0.25` / width `150`으로 `croppedFace`한 것. `/compare`의 `image_a` |

N은 설정의 "수집할 원본 frame 수"로 1~20에서 고르며 기본값은 4입니다. `image_b`는 frame을 담을 때마다 덮어써서 마지막 장의 crop이 남습니다. 결과 화면에 구성과 합계를 표시하고, `CapturedImageCompositionTest`가 이 구성을 고정합니다.

촬영 루프는 검사만 합니다. 검사를 모두 통과한 frame을 N장 모으면 결과 화면으로 넘어가고, 거기서 `finalizeRetainedFrames()`가 liveness 판정과 JPEG 인코딩을 한 번에 처리합니다. 그래서 추론 N번이면 촬영이 끝납니다. 중간에 조건을 벗어난 frame이 나오면 모아 둔 것을 버리고 처음부터 다시 담습니다. liveness가 연속 frame을 전제로 판단하므로 수집본도 연속이어야 하기 때문입니다.

N을 `4`보다 작게 두면 liveness 판정에 필요한 연속 4장이 모이지 않아 liveness 값이 나오지 않습니다. 결과 화면에 그 사실을 표시합니다.

결과 화면의 "앨범에 저장"은 위 이미지를 기기 앨범 `Pictures/FaceSDK Android Test`에 JPEG로 남깁니다. 판정 요약은 MediaStore의 `DESCRIPTION`에 함께 기록합니다. Android 10 미만에서는 저장 직전에 `WRITE_EXTERNAL_STORAGE` 권한을 요청합니다.

앨범 이미지는 EXIF 방향을 반영해 최대 2048px로 정규화한 뒤 native `DetectFaceInSingleImage()`로 얼굴을 검출합니다. crop 계산은 기존 AAR의 `ALCImageUtil.croppedFace()`와 동일합니다. 촬영 화면은 조건을 만족한 frame이 위 표의 원본 장수만큼 확인되면 수동 버튼 없이 결과 화면으로 이동합니다.

## 핵심 구조

```text
app (Android/Compose)
 ├─ ui                  Config 편집, lifecycle/결과/진단 표시
 ├─ camera              CameraX → 독립 NV21 buffer
 ├─ engine              FaceSDK JAR/JNI adapter, 직렬화된 native lifecycle
 ├─ server              Face Server multipart API (Retrofit/OkHttp)
 ├─ storage             촬영 frame의 기기 앨범(MediaStore) 저장
 └─ model               manifest 기반 model 설치·SHA-256 검증·cache
          │
          ▼
engine-core (pure Kotlin)
 ├─ FaceEngine          고객 코드가 의존할 lifecycle contract
 ├─ SdkConfig           immutable initialization snapshot
 ├─ FaceValidation      촬영 가이드 판정(ALCFaceResult 대응)
 └─ EngineResult        typed error/result
```

`engine-core`는 Android UI와 FaceSDK JAR에 의존하지 않습니다. 고객사 UI가 XML/View이거나 headless Service여도 같은 contract를 사용할 수 있습니다. `app`은 구현 예시이며 SDK public API가 아닙니다.

## Guide 명칭 매핑

Sample의 이름은 *Alchera FaceSDK Developer Guide v1.16.4*(이하 FaceSDK Guide)와 *Alchera Face Trust Lite Android Developer Guide v1.3.1*(이하 Lite Guide)의 이름을 그대로 따릅니다. Guide를 보고 코드를 찾을 수 있게 하는 것이 목적이므로, 두 이름이 충돌하면 SDK를 직접 호출하는 쪽(FaceSDK Guide)을 우선합니다.

Guide 문서에는 오타와 상충하는 설명이 있어, 판단이 갈리는 항목은 두 개의 실제 구현을 근거로 삼았습니다.

- `app/lib/AlcheraFaceSDK.jar`의 `javap` 결과 (native API의 실제 signature)
- `AlcheraFaceSDKPro` AAR source의 `ALCFaceSDK`, `ALCFaceValidation`, `ALCFaceDetection` (Lite sample이 실제로 호출하는 wrapper)

| Sample | 대응하는 Guide API |
|---|---|
| `FaceEngine.initialize` | `FaceSDK.Initialize(String)` + 각 extension의 `Enable(boolean)` |
| `FaceEngine.detectFaceInContinuousImage(FaceFrame)` | `FaceSDK.DetectFaceInContinuousImage(InputImage)` |
| `FaceEngine.reconfigure(SdkConfig)` | `SetMaxDetectableCount` / `SetDetectableSize` / `SetDetectingInterval` + 부족한 extension만 `Enable(boolean)` |
| `FaceEngine.detectFaceInSingleImage(ByteArray, FaceCropSpec)` | `FaceSDK.DetectFaceInSingleImage(InputImage)` |
| `FaceEngine.probeFaces(FaceFrame)` | `FaceSDK.DetectFaceInSingleImage(InputImage)` (방향 보정 전용, extension 계산 생략) |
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

### Lite sample(`ALCFaceSDK`)과의 대응

Lite sample은 native API를 직접 부르지 않고 `AlcheraFaceSDKPro` AAR의 `ALCFaceSDK` wrapper를 씁니다. 이 sample은 wrapper 없이 native API를 직접 호출하므로, 같은 일을 하는 지점을 아래처럼 맞췄습니다.

| Sample | `ALCFaceSDK` / Lite sample |
|---|---|
| `FaceEngine.initialize` | `startSDK()` → `installModel()` (model 설치 → `Initialize` → extension `Enable` → `checkModelValidation` → 검출 설정) |
| `EngineObserver` / `EngineResult` | `setSDKInstallCallBack { result -> }` (성공 `0`, 실패 `1`) |
| `EngineInfo.licenseExpireDate` | `getLicenseExpireDate()` |
| `FaceEngine.deinitialize` | `deInitialize()` |
| `AndroidFaceEngine.warmup` | `checkModelValidation()` |
| `ValidationProfile` | `ALCFaceValidationConfig`의 `DISABLE` / `GENERAL` / `FINANCE` / `ENTERANCE` |
| `FaceValidationRules` | `ALCFaceValidationConfig`의 `VALID_*` 필드 |
| `FaceValidationInfo` | `ALCFaceValidationInfo` (`ALCFaceValidation.extractFaceStatus`의 결과) |
| `FaceResultCode` | `ALCFaceResult` |
| `FaceResultEvaluator.evaluate` | `VerifyFaceFragment.extractDetectionResult` |
| `FaceResultEvaluator.guideMessage` | `VerifyFaceFragment.faceDetectionResultToString` |
| `PolicyConfig`의 threshold | `ALCFaceSDK`의 `livenessThreshold`, `imageQualityThreshold`, `antispoofingFaceQualityThreshold`, `maskThreshold`, `landmarkThreshold` |

`FaceResultCode`는 `ALCFaceResult`의 값을 모두 유지하지만, 이 sample이 실제로 반환하는 값은 그 부분집합입니다. 나머지(`ERR_OCCLUDED`, `ERR_EYE_CLOSED`, `ERR_MULTIPLE_FACES` 등)는 아직 구현하지 않은 기능에 속하며, 기능을 추가할 때 이름을 새로 만들지 않도록 남겨 두었습니다.

### Guide 표기가 어긋나는 부분의 판단 근거

- FaceSDK Guide Java 절의 `Deinitilaize()`는 오타이며 실제 JAR의 이름인 `Deinitialize()`를 사용합니다.
- Lite Guide의 `ALCFaceValidationInfo` 표와 `ALCFaceResult` 표는 pitch over/under 설명이 서로 반대입니다. `ALCFaceResult`의 주석(`errPitchOver`=고개를 내렸을 때)과 Lite sample의 안내 문구(`errPitchOver`→"고개를 들어주세요.")가 서로 일치하므로 그쪽을 따릅니다. 즉 `pitchDegree`가 커질수록 고개를 숙인 상태이고, `isValidPitchOver`는 `pitchDegree < pitchMax`입니다.
- 마스크는 Lite Guide의 "Threshold 보다 낮을 경우 마스크 착용으로 판단"에 따라 다른 판정과 방향이 반대이므로, 헷갈리지 않도록 `ThresholdCheck`가 아닌 별도 타입 `MaskCheck.isMasked`로 노출합니다.
- `CheckLivenessFromBGRImage`는 4 frame이 쌓여야 유효하므로, 그 전까지 `LivenessCheck.check`는 `null`이고 촬영 완료로 판정하지 않습니다.
- 얼굴 비교는 `FeatureExtension.ExtractFeature`로 512차원 vector를 뽑아 `ComputeDistance`로 거리를 재는 방식입니다. **거리는 작을수록 같은 사람**이라 다른 threshold와 부등호 방향이 반대이므로, `ThresholdCheck`를 쓰지 않고 별도 타입 `FaceMatch`로 노출합니다. 서버 `/compare`의 `similarity_confidence`는 반대로 클수록 같은 사람이며 model도 다르므로, 두 수치를 직접 비교하면 안 됩니다. 화면에서도 각각 "On-device 검출"과 "Face Server" 카드로 나누어 표시합니다.
- 실장비(UBio-X Face Premium) 실측값입니다. 같은 얼굴끼리는 거리 `-1.2e-7`(사실상 0)에 확률 100%, 다른 사람끼리는 거리 `0.5581`에 확률 1.7%가 나와 기본 threshold `0.3338`을 사이에 두고 갈립니다. 부동소수 오차로 거리가 아주 작은 음수가 될 수 있습니다.
- `PolicyConfig.faceMatchThreshold` 기본값 `0.3338f`는 wrapper의 얼굴 대 얼굴 1:1 인증 기준(`ALCFaceAuth.FACE_MATCHING_THRESHOLD`)입니다. 신분증 사진처럼 화질이 다른 입력을 비교한다면 wrapper는 더 엄격한 `0.26f`(`ALCIDAuth.FACE_MATCHING_DISTANCE`)를 씁니다. 함께 표시하는 확률은 wrapper의 `extractConfidence`와 같은 식으로 환산한 표시용 값이며, 통과 판정은 거리와 threshold로만 합니다. wrapper는 이 환산에 Apache commons-math를 쓰지만 그 library 하나가 이 app 전체 code보다 커서, 정규분포 누적함수를 직접 두고 교과서 값으로 검증합니다(`FaceMatchConfidenceTest`).
- 특징 vector는 생체정보이므로 화면 상태나 log에 싣지 않습니다. ViewModel 내부에만 보관하고 화면에는 비교 결과인 `FaceMatch`만 내보냅니다.
- `PolicyConfig.livenessThreshold`는 Client Mode 전용이며 `ALCFaceSDK.livenessThreshold`와 같은 `0.8808f`입니다. Server Mode는 Face Server가 다른 model로 판정하므로 이 값을 쓰지 않고 응답의 `threshold_info.auto_approve.min`과 `is_live`를 그대로 따릅니다. 앱이 임의의 기준으로 서버 판정을 다시 매기면 서버와 결론이 갈리기 때문입니다. threshold는 model 버전에 종속적이므로 `ALCFaceSDK`는 model을 원격에서 받을 때 asset 서버 응답으로 덮어쓰지만, 이 sample은 model을 asset에 동봉하므로 model 교체 시 값을 직접 갱신해야 합니다.

### 검사 preset과 판정식

`FaceValidationRules`의 값과 `FaceValidationEvaluator`의 계산식은 `ALCFaceValidationConfig.setByType`, `ALCFaceValidation.extractFaceStatus`, `ALCFaceSDK.check*`를 그대로 옮긴 것입니다. 모든 기준값은 `0`이면 그 검사를 하지 않습니다.

| 항목 | GENERAL | FINANCE | ENTRANCE |
|---|---|---|---|
| `pitchMin` / `pitchMax` | -20 / 20 | -10 / 20 | -10 / 20 |
| `yawMax` | 20 | 10 | 20 |
| `rollMax` | 10 | 10 | 20 |
| `faceWidthMinRate` | 0.1 | 0.4 | 0 (미사용) |
| `faceWidthMaxRate` | 0.6 | 0.6 | 0.6 |
| `faceHeightMaxRate` | 0.6 | 0.44 | 0 (미사용) |
| `facePositionWidthRate` / `HeightRate` | 5 / 5 | 15 / 25 | 0 / 0 (미사용) |

Lite sample의 촬영 화면은 `FINANCE`를 사용합니다.

`isValidSizeMax`는 `ALCFaceValidation`을 따라 **높이 검사 `||` 폭 검사**로 계산합니다. 즉 높이와 폭을 모두 초과해야 "너무 가까움"으로 판정합니다. 폭만 또는 높이만 초과한 얼굴은 통과하므로, 최대 크기 검사를 더 엄격하게 걸려면 `FaceValidationEvaluator.evaluate`의 해당 줄을 `&&`로 바꿔야 합니다.

## Server 연동

`app/server` 패키지는 Face Server의 multipart API를 그대로 감쌉니다. 응답 DTO의 JSON key와 실패 코드 문구는 Lite sample(`FaceSDKLite-CS-Kotlin 2.0.9`)의 `RetrofitService`, `Constants`와 동일합니다.

| API | multipart part |
|---|---|
| `POST /compare` | `image_a`, `image_b`, `image_a_validate=N`, `image_b_validate=Y` |
| `POST /liveness/multiframe/v2` | `images`(zip), `frame_counts`, `filename_extension=jpg` |

```kotlin
val config = FaceServerConfig(baseUrl = "https://stg-face.useb.co.kr/")

when (val result = serverRepository.compare(config, referenceFaceJpeg, capturedFaceJpeg)) {
    is ServerResult.Success -> result.value.isMatch // match_result == 1
    is ServerResult.Failure -> show(result.error.message)
}
```

서버는 실패도 HTTP 200으로 내려주고 `return_msg.return_code`로 구분하므로, `FaceServerRepository`는 HTTP status와 `return_code`를 모두 확인한 뒤에만 `Success`를 반환합니다. `SUCC-0000`이 아니면 Lite sample과 같은 사용자 문구로 변환한 `ServerError`가 됩니다.

암호화 경로(`encrypt_mode`, `encrypted_image_a/b`, `encrypted_images`)는 요청 범위에서 제외했습니다. 적용하려면 파트 이름을 바꾸고 body를 `AES256` Base64 문자열로 교체한 뒤 `encrypt_mode=true` 파트를 추가하면 됩니다. `http://` endpoint를 사용할 경우 Android 9 이상에서는 별도 network security config가 필요합니다.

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

## 용량

2026-08-12 로컬 산출물과 실장비(UBio-X Face Premium, Android 11 / API 30, arm64-v8a) 실측입니다.
model package를 40개 전량으로 바로잡은 뒤의 값이므로, 그 이전 문서의 수치와는 비교하지 마세요.

### release APK 구성

| 항목 | 크기 | 비중 |
|---|---:|---:|
| `assets/bin` (model 40개 + license) | 45.7MB | 70% |
| `lib/*.so` (FaceSDK native) | 15.9MB | 24% |
| `classes.dex` (이 sample의 code 전체) | 3.2MB | 5% |
| 그 외 resource | 0.6MB | 1% |
| **arm64 release APK (압축 후)** | **52.8MB** | |

**APK의 94%가 고객사에서 제공하는 SDK binary와 model입니다.** 이 sample의 code를 어떻게 줄여도
전체 용량은 거의 움직이지 않습니다. R8과 resource shrink, ABI split은 이미 적용되어 있어
`classes.dex` 3.2MB에서 더 짜낼 여지는 크지 않습니다.

### 실제로 부담이 되는 곳은 설치 후 용량

같은 파일이 단말에 두 번씩 존재합니다.

| 위치 | 크기 | 이유 |
|---|---:|---|
| `base.apk` | 52.8MB | 설치된 APK 자체 |
| `.../lib/arm64` | 16MB | `useLegacyPackaging = true`라서 설치 시 `.so`를 APK 밖으로 풀어 둔다 |
| `files/facesdk/models` | 53MB | `Initialize(String)`이 file path만 받으므로 `ModelStore`가 assets에서 복사한다 |
| **합계** | **약 122MB** | APK 크기의 약 2.3배 |

### 줄일 수 있는 것과 그 대가

**`.so` 중복 16MB.** `useLegacyPackaging = false`로 두면 OS가 APK 안의 `.so`를 그대로
mmap하므로 사본이 생기지 않고 설치도 빨라집니다. 다만 이 설정은 API 23부터만 동작하므로
`minSdk`를 21에서 23으로 올려야 합니다. 지금 `minSdk 21`과 CameraX 1.4.x는 API 21/22 장비를
지원하려고 의도적으로 고른 값입니다. 실제 타깃이 API 23 미만을 포함하지 않는다면(확인된
장비는 API 30입니다) 이 16MB는 한 줄로 회수할 수 있습니다. 바꾼 뒤에는 native library가
`System.loadLibrary`로만 열리는지 실장비에서 반드시 확인해야 합니다. dlopen으로 경로를 직접
여는 SDK는 추출본이 없으면 실패합니다.

**model 중복 53MB.** SDK가 file path만 받으므로 복사 자체는 없앨 수 없습니다. 없애려면 model을
APK에 넣지 않고 provisioning 단계에서 단말에 직접 넣는 방식으로 바꿔야 합니다. kiosk처럼
설치 이미지를 직접 만드는 환경이라면 APK와 설치 용량을 동시에 45MB씩 줄일 수 있지만,
"APK 하나만 설치하면 동작한다"는 지금의 편의는 사라집니다.

용량 평가는 debug APK가 아니라 signing된 ABI별 release APK로 하고, 위 표처럼 설치 후
`files/` 사용량까지 합쳐서 봐야 합니다.

## 고객사 lifecycle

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

상태 흐름은 아래처럼 고정됩니다.

```text
NEW → PREPARING_MODEL → INITIALIZING_CORE → ENABLING_EXTENSIONS
    → WARMING_UP(optional) → READY → DEINITIALIZED
                              └────→ FAILED
```

- `SdkConfig`는 `initialize()` 호출 시 snapshot으로 고정됩니다.
- 같은 engine instance의 native 호출은 `Mutex`로 직렬화됩니다.
- `DEINITIALIZED` 또는 `FAILED` instance는 재사용하지 않고 `FaceEngineOwner`가 새 instance를 만듭니다.
- Camera frame은 `ImageProxy` 소유 메모리를 참조하지 않고 NV21 `ByteArray`로 복사한 뒤 즉시 `close()`합니다.
- 모든 SDK result는 `null`, `last_error`, 빈 face list를 확인하고 `EngineResult.Failure`로 변환합니다.

## Model과 초기화 비용 통제

`facesdk-model-manifest.properties`는 model set ID, SDK version, 파일별 SHA-256을 보관합니다. 최초 실행은 app-private storage의 staging directory에 복사·검증한 뒤 최종 directory로 전환합니다. 다음 실행은 receipt가 일치하면 검증된 cache를 재사용합니다.

**model directory에는 manifest에 등재된 파일만 복사됩니다.** `assets/bin`에 있어도 manifest에 없으면 APK 용량만 차지하고 SDK는 그 파일을 볼 수 없습니다. 이 상태에서는 `Initialize`가 성공한 뒤 추론 단계에서만 `CanNotReadModel`이 나기 때문에 원인을 찾기 어렵습니다. `ModelManifestTest`가 `assets/bin`과 manifest 목록, 파일별 SHA-256, `SdkConfig.DEFAULT_MODEL_SET_ID`와 `manifest.id`의 일치를 함께 검사하므로, model package를 교체하면 이 test가 먼저 실패합니다. manifest는 다음처럼 다시 생성합니다.

```bash
cd app/src/main/assets
for f in $(ls bin | grep -v '^\.' | sort); do
  echo "file.$f=$(shasum -a 256 "bin/$f" | cut -d' ' -f1)"
done
```

Sample UI에서는 고객이 Initialize/Warm-up 순서를 직접 조작하지 않습니다. **app이 켜지면 버튼을 누르기 전에 SDK를 미리 올립니다.** 이 장비에서 init은 7.1초가 걸리고 그중 6초가 extension model 로딩이라, 버튼을 누른 뒤에 시작하면 그 시간을 사용자가 그대로 기다립니다. 시작 화면을 읽는 동안 배경에서 올려 두면 누르는 즉시 다음 화면으로 넘어가고, 아직 준비 중일 때 눌렀다면 그 요청을 기억해 두었다가 끝나는 즉시 이동합니다(`DeviceSampleUiState.pendingStep`). 그래서 화면 이동을 막는 조건은 "engine이 바쁨"(`isInitializing`)이 아니라 "사용자가 요청한 전환을 기다리는 중"(`isAwaitingEngine`)입니다. 전자로 막으면 app을 켠 직후 몇 초 동안 설정 버튼까지 먹통이 됩니다. 시작 시 전체 `bin` directory를 model path로 전달하고, 설정에서 허용한 `FEATURE + ANTISPOOFING`까지 포함해 Client Mode와 같은 구성으로 Enable한 뒤 자동 warm-up합니다. 얼굴 검출은 확장이 아니라 SDK 기본 기능이므로 별도 Enable이 필요하지 않습니다. 최초 init과 warm-up은 이 한 번뿐입니다. 그 뒤 Mode를 오가거나 설정을 바꿔도 `reconfigure()`가 살아 있는 instance에 값만 다시 적용하므로 기다릴 일이 없습니다. threshold와 검사 기준은 SDK에 넣지 않고 Kotlin에서 비교하므로 SDK 호출이 아예 필요 없고, 검출 설정은 실시간 setter가 있으며, extension은 살아 있는 instance에도 `Enable()`할 수 있습니다. SDK에 extension을 되돌리는 `Disable()`이 없으므로 한 번 켠 extension은 그대로 두고 추론에서 쓸지 여부만 config로 정합니다. 그래서 Server Mode로 넘어가도 `FEATURE + ANTISPOOFING` 계산은 빠지고 초기화는 일어나지 않습니다. 전체 초기화로 되돌아가는 경우는 model set 교체뿐입니다. extension model/license가 없으면 `Enable()`의 native error를 화면에 표시합니다. Warm-up image에 얼굴이 없더라도 detection 호출 자체의 예열은 인정하여 SDK `READY` 전환을 막지 않으며, 얼굴이 검출된 경우에만 extension별 warm-up을 추가 수행합니다.

Validation preset은 `ALCFaceValidationConfig`와 동일하게 `DISABLED`, `GENERAL`, `FINANCE`, `ENTRANCE`를 제공하고 고객 숫자 입력을 받는 `CUSTOM`을 추가합니다. 각 preset의 실제 값은 [검사 preset과 판정식](#검사-preset과-판정식)에 있습니다. CUSTOM은 pitch min/max, yaw/roll max, 얼굴 width/height 비율, 중앙 위치 허용률을 직접 입력하며 `SdkConfigValidator`가 범위를 검사합니다. 각 값에 `0`을 넣으면 그 검사만 끌 수 있습니다.

preset은 `setByType`의 고정값이라 값을 바꿀 수 없으므로, 설정 화면의 **"이 값으로 CUSTOM 편집"** 은 현재 preset 값을 그대로 복사해 `CUSTOM`으로 전환합니다. "GENERAL에서 yaw만 완화" 같은 조정을 기준값을 다시 입력하지 않고 시작할 수 있습니다.

```kotlin
val customPolicy = PolicyConfig(
    validationProfile = ValidationProfile.CUSTOM,
    customValidationRules = GENERAL_VALIDATION_RULES.copy(
        yawMax = 15f,
        faceWidthMinRate = 0.25f,
    ),
)
```

`PolicyConfig`의 threshold 다섯 개(`faceQualityThreshold`, `antispoofingFaceQualityThreshold`, `livenessThreshold`, `faceMaskThreshold`, `landmarkThreshold`)도 설정의 **"판정 threshold"** 에서 조정합니다. 촬영 화면 하단에 실측값과 기준값이 나란히 보이므로, 특정 항목만 계속 `FAIL`이면 그 값을 보고 조정한 뒤 Mode를 다시 선택하면 됩니다. threshold는 model 버전에 종속적이므로 조정값은 검증 목적으로만 쓰고, 운영값은 model과 함께 관리해야 합니다. "SDK 기본값으로 되돌리기"는 preset과 threshold를 모두 `PolicyConfig()` 기본값으로 돌립니다.

## 기존 AAR Sample 대비 변경

| Before | After |
|---|---|
| AAR가 SDK와 integration policy를 함께 은닉 | JAR/JNI adapter와 policy를 source로 노출 |
| Activity 중심 초기화/종료 | `FaceEngine`의 명시적 lifecycle |
| 설정 변경 시 적용 시점이 불명확 | immutable initialization snapshot |
| AAR 내부 validation preset | `GENERAL`/`FINANCE`/`ENTRANCE` source policy 공개 + 고객 `CUSTOM` 숫자 입력 |
| SDK/서버 개념이 sample 고유 이름으로 감춰짐 | Guide의 함수·타입 이름을 그대로 사용 |
| Initialize/Warm-up을 사용자가 직접 선택 | 시작/Mode 선택 시 활성 기능 기준 자동 실행 |
| model copy/version 관계가 불명확 | model manifest, hash, cache receipt |
| UI thread와 native 호출 결합 가능 | ViewModel coroutine + native call serialization |
| 오류 문자열 위주 | stage/code/native error가 포함된 typed error |

## 하위 호환성 영향

- 기존 모바일용 `FaceSdkPro.aar` public API는 이 sample에서 변경하지 않습니다. 기존 고객은 AAR 경로를 계속 사용할 수 있습니다.
- 새 장비용 contract는 기존 AAR API와 binary/source compatible하지 않습니다. 마이그레이션 시 import, 초기화, frame 입력, 종료 코드를 변경해야 합니다.
- Guide 명칭 정렬 과정에서 `engine-core` contract의 이름이 바뀌었습니다. 이전 draft를 이미 사용 중이라면 `FaceFeature`→`SdkExtension`, `SdkConfig.enabledFeatures`→`enabledExtensions`, `detectFace`→`detectFaceInContinuousImage(FaceFrame)`, `cropFace`→`detectFaceInSingleImage(ByteArray, FaceCropSpec)`, `DetectedFace.trackingId`→`id`로 이전해야 합니다. 위 매핑표가 전체 목록입니다.
- camera frame 검출은 `DetectFaceInContinuousImage`를 사용합니다. 연속 영상에서 SDK가 추적을 쓰므로 매 frame 전체 검출을 도는 `DetectFaceInSingleImage`보다 쌉니다. 한때 이 경로가 `CanNotReadModel`로 실패해 single로 우회했는데, 원인은 model manifest에 40개 중 19개만 등재해 추적 model이 설치되지 않은 것이었습니다. manifest를 전체로 바로잡은 뒤 continuous로 되돌렸습니다. 추적이 동작하므로 `DetectedFace.id`가 실제 값을 가지며, ID가 바뀌면 다른 사람으로 보고 liveness frame buffer를 비웁니다. 얼굴이 사라진 frame도 같은 경계입니다.
- `detection.detectingInterval`은 `SetDetectingInterval(n)`으로 넘어가며 "새 얼굴을 찾는 간격"입니다. 기본값 `1`은 매 frame 새 얼굴을 찾는다는 뜻이라, 추적으로 얻는 이득이 가장 작은 대신 새 사람이 들어왔을 때 반응이 가장 빠릅니다. 더 줄여야 하면 이 값을 올리세요. 대신 그 frame 수만큼 새 얼굴 인식이 늦어집니다.
- 앨범 기준 사진과 방향 자동 보정은 계속 `DetectFaceInSingleImage`를 씁니다. 한 장짜리 입력이고, 보정은 같은 frame을 네 방향으로 돌려 보므로 추적 상태를 남기면 안 됩니다.
- 얼굴 검출은 확장이 아니므로 `SdkExtension`에서 제외했고, 필수 확장은 `ATTRIBUTE` 하나입니다.
- `ValidationProfile.FINANCE`, `ENTRANCE`는 Lite Guide의 preset과 맞추기 위해 다시 제공합니다.
- `DetectionReport`의 `featureQuality`/`maskConfidence`/`livenessConfidence` float 필드는 confidence와 threshold, 판정을 함께 담는 `ThresholdCheck`/`MaskCheck`/`LivenessCheck`로 대체되었습니다.
- 기존 XML sample의 minSdk 16과 달리 이 Compose sample은 minSdk 21입니다. API 16~20 장비는 별도 View-based UI module이 필요하지만 `engine-core` contract는 재사용할 수 있습니다.
- `SdkConfig`, `FaceEngine`, `EngineErrorCode`를 고객 공개 API로 확정하기 전 semantic versioning과 deprecation 정책 검토가 필요합니다.

## 얼굴이 검출되지 않을 때 확인하는 log

camera preview는 뜨는데 얼굴이 잡히지 않을 때, 원인은 아래 네 구간 중 하나입니다.
`FaceSdkSample` tag의 log가 각 구간을 구분해 줍니다.

```bash
adb logcat -s FaceSdkSample                        # 요약 log(1초에 한 줄)
adb shell setprop log.tag.FaceSdkSample VERBOSE    # frame 단위 상세 log까지
```

요약 한 줄은 다음과 같습니다.

```
arrived=30 analyzed=12 face=0 drop.busy=18 infer=71ms fps=12.0 input=1280x720 view=270 sdk=0 base=270 user=90 mirror=true result=ERR_NO_FACE
```

대괄호 안은 추론 한 번을 SDK 호출 단위로 나눈 평균 시간입니다.

```
infer=1707ms [input=9 detect=131 landmark=28 mask=24 quality=812 fasQuality=298 liveness=405]
```

`input`은 `GetInputImageFromNV21Buffer`(NV21 회전 + BGR 변환), `detect`는 `DetectFaceInContinuousImage`이고 나머지는 각 extension 호출입니다. `detect`는 새 얼굴을 찾는 frame에서만 크고 추적으로 따라가는 frame에서는 작습니다. 호출하지 않은 단계는 표시되지 않습니다. 추론이 느릴 때 어떤 extension을 끄거나 호출 빈도를 낮출지 이 값으로 정합니다. 얼굴이 검출되지 않은 frame은 extension을 호출하지 않으므로 `input`과 `detect`만 나옵니다. 촬영 화면 하단에도 debug build에서 같은 값과 가장 느린 단계를 표시합니다.

`liveness`와 JPEG 인코딩은 촬영 루프에 없습니다. 통과한 frame은 engine이 원본 BGR(`InputImage`)과 native `Face`째로 보관하고, 필요한 장수를 채운 뒤 `finalizeRetainedFrames()`가 liveness 판정과 인코딩을 한 번에 처리합니다. 촬영 루프에서 하면 frame마다 liveness 약 400ms와 인코딩 200ms 안팎이 붙어 "수집중" 구간이 그만큼 길어집니다. 참고 구현인 Lite sample도 같은 위치를 씁니다. 촬영 루프에서는 검사만 하고, `ResultFragment`에서 저장한 이미지로 liveness를 판정합니다.

보관한 것이 BGR과 native `Face`이므로 NV21 재변환도 재검출도 하지 않습니다. 예전에는 수집 frame마다 `GetInputImageFromNV21Buffer`를 한 번 더 부르고, BGR을 픽셀 단위 루프로 `ARGB_8888` Bitmap으로 옮긴 뒤 품질 100 JPEG로 인코딩했습니다. 장당 약 11MB를 잡았다 버리는 셈이어서 힙이 작은 장비에서 GC 정지가 잦았습니다. 보관 비용은 장당 `width * height * 3` byte(1280x720이면 약 2.7MB)이므로, 설정에서 수집 장수를 크게 올리면 그만큼 상주 메모리가 늘어납니다.

단계별 비용 차이가 크기 때문에 싼 단계부터 계산하고, 탈락이 확정되면 남은 단계를 호출하지 않습니다. `landmark`와 `mask`는 합쳐도 50ms 남짓이라 항상 계산하고, 그 결과로 이미 탈락이면 `fasQuality`(약 300ms) · `quality`(약 800ms) · `liveness`(약 400ms)를 건너뜁니다. 남은 단계도 하나씩 계산할 때마다 다시 판정해 탈락하면 멈춥니다. 어디서 멈출지는 `FaceResultEvaluator`가 정합니다. 우선순위를 추론 코드에 다시 적으면 두 곳이 어긋났을 때 화면에 보이는 error와 실제로 멈춘 이유가 달라집니다.

덕분에 사용자가 자세를 잡는 동안의 frame은 200ms 안팎으로 끝나 안내 문구가 제때 바뀝니다. 다만 모든 검사를 통과하는 frame은 여전히 전체 비용을 냅니다. 탈락한 frame이 나오면 보관본을 버리고 처음부터 다시 모읍니다. `CheckLivenessFromBGRImage`가 연속된 frame을 전제로 판단하므로 보관본도 연속이어야 합니다. 추적 ID가 바뀌거나 얼굴이 사라진 frame도 같은 경계로 봅니다. `CheckLivenessFromBGRImage`는 연속된 frame을 전제로 판단하기 때문에, 중간이 빈 채로 이어서 세면 판정 근거가 흐트러집니다. 그래서 자세가 흔들리면 liveness는 4장부터 다시 모읍니다.

| 증상 | 보이는 값 | 원인 |
|---|---|---|
| `첫 analyzer frame` log가 없음 | - | CameraX analyzer가 동작하지 않음. `camera bound` log와 권한을 확인 |
| `arrived`만 늘고 `analyzed=0` | `drop.notReady` | engine이 READY가 아님. `init 실패` log 확인 |
| `analyzed`가 `arrived`보다 크게 작음 | `drop.busy` | 추론이 camera fps를 못 따라감. 해상도/extension을 줄여야 함 |
| `analyzed`는 도는데 `face=0` | `input=WxH view=D sdk=D` | SDK에 들어간 영상의 방향이 틀리거나 해상도가 낮음. 설정에서 방향 보정을 초기화해 자동 보정을 다시 돌리고, `input`이 1280x720인지 확인 |
| 얼굴은 잡히는데 통과가 안 됨 | `result=`, `validation=` | 판정 단계에서 걸림. 상세 log의 `validation=` 항목이 실패 항목을 나열 |
| 얼굴이 잡히면 `infer=`가 급등 | `[...]` 단계 분해 | extension 계산 비용. 가장 큰 단계에 해당하는 extension을 설정에서 끄고 다시 측정 |

방향 문제를 볼 때 핵심은 `GetInputImageFromNV21Buffer` log입니다.

```
GetInputImageFromNV21Buffer nv21 640x480 direction=3 mirrored=true -> InputImage 480x640
```

`direction`은 `rotationDegrees / 90`이고 SDK는 이 값만큼 시계 방향으로 돌린 뒤 검출합니다
(`com_alcherainc_facesdk_FaceSDK.cc`의 `transpose` + `flip` 구현).
따라서 `InputImage`의 폭·높이가 사람이 서 있는 방향과 맞아야 검출됩니다.

debug build에서는 같은 지표가 촬영 화면 하단에도 표시되므로, adb를 붙이기 어려운 IoT 장비에서는
화면만 보고도 어느 구간에서 막혔는지 구분할 수 있습니다.

### 추론 단계의 `CanNotReadModel`

`Initialize`는 성공했는데 추론에서 "모델 파일을 읽는데 실패하였음"이 나오는 경우가 있습니다.
model directory에는 asset 전체가 아니라 `facesdk-model-manifest.properties`에 등재된 파일만 복사되므로,
필요한 model이 애초에 설치되지 않았을 수 있습니다. 초기화 log에 설치된 파일 목록이 그대로 남습니다.

```
model 준비 완료 id=... reused=true dir=/data/... files=19 [1.1q,1.2q,...,license.cer]
```

`files=`의 개수가 `assets/bin`의 파일 수보다 적다면 manifest 등재가 빠진 것입니다.
manifest를 다시 생성하면 다음 실행에서 model directory가 통째로 교체됩니다.

## 실제 장비 검증 체크리스트

- ARM32/ARM64 각 chipset에서 cold/warm process의 단계별 초기화 시간
- `WarmupMode`별 첫 inference latency, steady-state FPS, CPU/RAM/thermal
- 전면 camera rotation/mirror 및 vendor별 YUV row/pixel stride
- 앱 background/foreground, camera disconnect, 권한 거부, storage 부족
- model/license 손상, 버전 불일치, native library load 실패
- Release/R8 APK의 기능별 결과와 장시간 반복 실행 후 native memory 증가
- croppedFace를 이용한 기준 사진 feature 추출과 촬영 얼굴 비교 threshold 검증
- 실제 Face Server를 상대로 한 `/compare`, `/liveness/multiframe/v2` 응답과 `return_code` 처리
- 고객사 Server API endpoint, 인증, timeout/retry, 개인정보 전송 정책 검증

현재 확인하지 못한 리스크: 실제 IoT 장비의 camera HAL/rotation 차이, SDK license의 장비별 동작, ARM32 native runtime 결과, warm-up image 유효성 및 장시간 thermal 성능은 로컬 빌드만으로 검증할 수 없습니다. Server 연동은 Lite sample의 요청 형식을 그대로 옮기고 `MockWebServer` 단위 테스트로만 확인했으므로, 실제 Face Server 응답과 인증 규격은 별도 검증이 필요합니다.

## Compose 선택

새 sample의 canonical UI는 Compose로 유지합니다. 설정 중심 화면의 상태 표현과 고객사 수정 가독성이 좋고 Android의 현재 UI 방향에 부합합니다. 단, Compose 자체가 native inference 성능을 개선하지는 않으므로 Release build, Baseline Profile, 실제 장비 Macrobenchmark를 별도로 적용해야 합니다. XML 수요가 확인되면 SDK를 복제하지 않고 동일 `engine-core`를 사용하는 얇은 View sample만 추가합니다.
