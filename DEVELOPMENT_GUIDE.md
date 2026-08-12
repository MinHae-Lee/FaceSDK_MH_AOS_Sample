# 후속 개발 가이드

이 문서는 `FaceSDK Android Test`를 이어서 개발할 때 필요한 최소 규칙과 작업 순서를 정리합니다. 상세 구조와 SDK/model 배치 방법은 [README](README.md)를 먼저 확인합니다.

## 1. 개발 환경 준비

- Android Studio에서 repository root를 엽니다.
- JDK 17 또는 Android Studio bundled JBR 21을 사용합니다. 현재 Gradle 조합은 JDK 26에서 동작하지 않습니다.
- 고객 배포물은 아래 고정 경로에 직접 배치합니다.

```text
app/lib/                         FaceSDK JAR 및 ABI별 .so
app/src/main/assets/bin/         model 및 license.cer
```

두 경로는 Git에서 제외됩니다. SDK/model을 교체했다면 `app/src/main/assets/facesdk-model-manifest.properties`의 version, model ID, SHA-256을 함께 수정합니다.

- clone한 뒤 한 번 `sh tools/git-hooks/install.sh`를 실행합니다. Git은 hook을 저장소에 담아 배포하지 못하므로 각자 설치해야 합니다.

## 1-1. Jira 연동

Jira는 **브랜치 이름, 커밋 메시지, PR 제목**에서 이슈 키를 읽어 해당 이슈의 개발 패널에 붙입니다. 이슈 키를 적는 것만으로는 아무 일도 일어나지 않고, Jira 사이트에 GitHub for Jira 앱을 설치해 이 저장소를 연결해 두어야 동작합니다. 연결은 Jira 사이트 관리자와 저장소 admin 권한이 필요한 설정 작업이며, 한 번 연결하면 Jira가 스스로 읽어 가므로 CI 배선은 필요 없습니다.

키는 문자열 어디에 있어도 앞뒤가 영숫자만 아니면 인식되므로, Jira가 제안하는 브랜치 이름을 그대로 쓸 필요는 없습니다. 그 이름은 이슈 요약을 기계적으로 slug로 바꾼 것이라 `IoT`가 `io-t`로 깨집니다. 아래 규칙을 씁니다.

```text
브랜치   Feature/02-FASMH-84-facesdk-bgr14.4-IoT-20260812
커밋     FASMH-84 결과 화면이 서버의 얼굴 비교를 감추고 있던 것을 고침
PR 제목  FASMH-84: Client Mode 얼굴 비교 추가와 제품화 정비
```

커밋의 키는 손으로 적지 않습니다. `tools/git-hooks/prepare-commit-msg`가 브랜치 이름에서 키를 뽑아 제목 앞에 붙입니다. 손으로 적는 규칙은 반드시 빠지고, 키가 빠진 커밋은 Jira에 조용히 누락됩니다.

hook은 붙일 근거가 없으면 아무것도 하지 않고 커밋을 통과시킵니다. 키가 없는 브랜치(`main` 등), rebase 중처럼 HEAD가 브랜치를 가리키지 않는 경우, merge와 squash 커밋, 이미 키가 적힌 메시지가 여기 해당합니다. 커밋을 막는 hook이 아닙니다.

같은 hook이 `Co-authored-by` trailer도 지웁니다. GitHub은 이 줄을 보고 커밋과 PR 화면에 아바타를 하나 더 그려서, 저장소에 그런 계정이 있는 것처럼 보이게 합니다. 도구가 자동으로 붙이는 줄이라 사람이 매번 지우는 것을 기억할 수 없으므로 커밋 시점에 없앱니다.

## 2. 수정 위치 찾기

| 작업 | 주요 파일 |
|---|---|
| 화면·사용자 흐름 | `app/.../ui/DeviceSampleScreen.kt` |
| 화면 상태·비동기 처리 | `app/.../ui/DeviceSampleViewModel.kt` |
| SDK/JNI 호출 | `app/.../engine/AndroidFaceEngine.kt` |
| SDK instance 생명주기 | `app/.../engine/FaceEngineOwner.kt` |
| CameraX session | `app/.../camera/CameraSession.kt` |
| YUV → NV21 변환 | `app/.../camera/Nv21FrameConverter.kt`, `Nv21PlaneCopy.kt` |
| 화면·SDK 회전 계산 | `engine-core/.../FrameOrientation.kt` |
| 화면 방향 자동 보정 | `app/.../engine/OrientationCalibrator.kt` |
| 장비에 저장하는 설정 | `app/.../settings/DeviceSettingsStore.kt` |
| model 설치·검증·cache | `app/.../model/ModelStore.kt` |
| Face Server 요청·응답 | `app/.../server/FaceServerRepository.kt` |
| 서버 endpoint·DTO·실패 코드 | `app/.../server/FaceServerApi.kt`, `FaceServerContract.kt` |
| 촬영 frame 앨범 저장 | `app/.../storage/CapturedImageGallery.kt` |
| 공개 contract·설정 | `engine-core/.../FaceEngine.kt`, `SdkConfig.kt` |
| validation 정책 | `engine-core/.../FaceValidation.kt` |

UI 변경은 `app` 안에서 끝내고, Android/Compose와 무관한 contract 및 정책만 `engine-core`에 둡니다.

## 2-1. 이름 규칙

이 sample의 클래스·함수·필드 이름은 Guide 문서의 이름을 그대로 사용합니다. 새 코드를 추가할 때도 같은 규칙을 지킵니다.

- SDK를 직접 호출하는 지점은 FaceSDK Guide의 Java API 이름을 씁니다(`detectFaceInSingleImage`, `maxDetectableCount` 등).
- 서버 규격과 촬영 가이드는 Lite Guide의 이름을 씁니다(`ALCFaceResult` → `FaceResultCode`, `image_a_validate` 등).
- 둘이 충돌하면 SDK 쪽을 우선하고, 선택 근거를 KDoc에 한 줄로 남깁니다.
- Guide 표기가 서로 어긋나는 항목(pitch over/under, 마스크 판정 방향 등)은 [README의 매핑표](README.md#guide-명칭-매핑)에 정리되어 있습니다. 새로 발견하면 같은 표에 추가합니다.

Guide 문서만으로 판단이 서지 않으면 문서 대신 두 개의 실제 구현을 확인합니다.

```bash
# 1. native API의 실제 signature
javap -cp app/lib/AlcheraFaceSDK.jar com.alcherainc.facesdk.FaceSDK

# 2. Lite sample이 호출하는 wrapper의 구현
#    release-046-.../AlcheraFaceSDKPro/src/main/java/com/alcherainc/facesdk/pro/
#      ALCFaceSDK.java                      threshold 기본값, check* 계산식, startSDK 순서
#      extension/validation/ALCFaceValidationConfig.java   preset 값
#      extension/validation/ALCFaceValidation.java         검사 항목 조합
#      extension/detection/ALCFaceDetection.java           frame 처리 순서
```

수치나 판정 방향을 바꿀 때는 그 근거가 된 파일과 함수 이름을 KDoc에 남깁니다.

## 3. 반드시 유지할 SDK 규칙

1. `initialize()` 완료와 `READY` 상태를 확인한 뒤 inference를 호출합니다.
2. 같은 SDK instance의 native 호출은 동시에 실행하지 않습니다.
3. `FAILED` 또는 `DEINITIALIZED` instance는 재사용하지 않고 새 instance를 생성합니다.
4. 얼굴 검출은 확장이 아니므로 Enable하지 않고, 필수 확장인 `ATTRIBUTE`는 항상 Enable합니다.
5. `FEATURE + ANTISPOOFING`은 Client Mode에서 model이 준비된 경우 추가합니다.
6. `ImageProxy` data는 별도 `ByteArray`로 복사한 뒤 반드시 `close()`합니다.
7. native result의 `null`, 빈 face list, `last_error`를 모두 확인하고 `EngineResult.Failure`로 변환합니다.
8. `Bitmap`, stream, native buffer의 소유권과 해제 시점을 변경할 때는 반복 실행으로 memory 증가 여부를 확인합니다.
9. 새 입력 영상을 시작하면 `resetTrackState()`로 추적 상태와 liveness frame buffer를 함께 비웁니다. `CheckLivenessFromBGRImage`는 4 frame이 쌓이기 전까지 유효하지 않습니다. camera frame 검출은 `DetectFaceInContinuousImage`라 추적 ID가 실제 값을 가지므로, ID가 바뀌거나 얼굴이 사라진 frame을 경계로 buffer를 비우는 현재 규칙을 유지하세요.
10. **`Deinitialize()` 뒤에는 SDK도 extension도 건드리지 않습니다.** 종료 후 정리 코드는 `clearReferences()`처럼 Kotlin 참조만 비워야 합니다. 예전에 여기서 `ResetInputBGRLivenessChecker()`를 부르다가 설정·Mode 변경마다 앱이 죽었습니다. SDK는 context pool이 빈 상태에서 호출되면 C++ `std::runtime_error("There is no Context registered in context pool")`를 던지는데, 이건 Java 예외로 넘어오지 않아 `runCatching`으로 막을 수 없고 `std::terminate`를 거쳐 SIGABRT로 프로세스가 죽습니다. tombstone의 abort message와 `libAlcheraFaceSDK.so` frame으로 확인할 수 있습니다.

UI에서 Initialize/Warm-up 버튼을 다시 노출하기보다는, 사용자가 Mode와 Config를 선택하면 `ViewModel`이 lifecycle을 순서대로 수행하도록 유지하는 것이 기본 방향입니다.

## 3-1. 회전과 frame buffer의 불변식

두 가지는 코드를 읽어서는 드러나지 않고, 깨져도 crash 없이 검출률만 떨어집니다. 관련 코드를 고칠 때 먼저 확인하세요.

**`Preview`와 `ImageAnalysis`의 `targetRotation`은 항상 같아야 합니다.** `FrameOrientation`은 `PreviewView`가 쓰는 기준각과 `ImageProxy.imageInfo.rotationDegrees`가 같다는 전제 위에서 화면과 SDK 각도를 유도합니다. `CameraSession`의 `DisplayManager.DisplayListener`가 두 use case를 함께 갱신해 이 전제를 지킵니다. 한쪽만 바꾸는 코드를 추가하면 화면은 멀쩡한데 SDK 입력만 어긋납니다.

각도 계산을 새로 추가하지 마세요. 화면은 `viewRotationDegrees`, SDK는 `sdkRotationDegrees`만 씁니다. 두 값의 부호가 다른 이유(회전과 좌우반전의 순서 차이)는 `FrameOrientation`의 KDoc과 `FrameOrientationTest`에 있습니다.

**`Nv21FrameConverter`의 목적지 buffer는 재사용됩니다.** frame을 비동기로 오래 들고 있는 코드를 추가하면 다음 frame이 그 내용을 덮어씁니다. 현재는 `tryAcquireFrame()`의 `inferenceBusy`가 동시 처리 frame을 한 장으로 제한하고, `collectCapturedFrame`까지 모두 `inferenceBusy.set(false)` 이전에 끝나므로 안전합니다. 이 수명 결합을 바꾸려면 buffer를 복사하거나 `BUFFER_COUNT`를 늘려야 합니다.

## 4. 일반적인 변경 절차

### Config 또는 validation 추가

1. `engine-core`의 immutable config에 값을 추가합니다.
2. `SdkConfigValidator`에 범위 및 상호 조건 검사를 추가합니다.
3. `AndroidFaceEngine`에서 native parameter로 변환합니다.
4. Compose 입력 UI와 ViewModel mapping을 추가합니다.
5. 정상값, 경계값, 잘못된 값 unit test를 추가합니다.

### FaceSDK 또는 model 교체

1. `app/lib`와 `assets/bin`을 새 package로 교체합니다.
2. 두 ABI에서 필요한 `.so`가 모두 존재하는지 확인합니다.
3. model manifest와 SHA-256을 갱신합니다. `assets/bin`의 **모든** 파일을 등재해야 합니다. 등재하지 않은 파일은 기기의 model directory로 복사되지 않고, 초기화는 통과한 뒤 추론에서만 `CanNotReadModel`로 드러납니다. `ModelManifestTest`가 이 누락을 검사합니다.
4. clean install 후 최초 실행과 cache 재사용 실행을 각각 측정합니다.
5. ARM32/ARM64에서 initialization, warm-up, detection 결과를 비교합니다.

### 새로운 화면 또는 Mode 추가

화면 상태는 ViewModel이 소유하고 Composable에는 표현과 사용자 event 전달만 둡니다. Mode나 설정이 SDK 구성을 바꾸면 `reconfigure()`로 살아 있는 instance에 적용하고, model set 교체처럼 그럴 수 없는 변경일 때만 전체 초기화로 되돌아갑니다. 새 config는 항상 명시적인 snapshot으로 넘겨 적용 시점을 분명히 합니다.

### 서버 API 추가 또는 변경

1. `FaceServerContract`에 경로와 파트 이름, 실패 코드 문구를 상수로 추가합니다.
2. `FaceServerApi`에 `@Multipart` 함수를 추가합니다. 파트 이름은 Retrofit 파라미터가 아니라 `createFormData`의 첫 인자로 결정됩니다.
3. `FaceServerRepository`에서 요청을 만들고 `call()`을 통해 HTTP status와 `return_code`를 모두 확인합니다. 서버는 실패도 HTTP 200으로 내려줍니다.
4. `MockWebServer` 테스트로 실제 전송된 multipart 파트 이름과 실패 코드 처리를 검증합니다.

암호화 경로가 필요해지면 파트 이름(`encrypted_*`)과 body 변환만 바꾸고, `encrypt_mode=true` 파트는 암호화할 때만 추가합니다. 평문 요청에 이 파트를 넣으면 서버가 거부합니다.

응답 DTO를 추가할 때는 반드시 field에 `@SerializedName`을 붙이세요. AGP 8은 R8 full mode가
기본이고, R8 full mode는 generic signature로만 참조되는 type을 도달 불가로 판단합니다. 응답 DTO는
`Response<T>`에만 등장하고 Gson이 reflection으로 채우므로, keep 규칙이 없으면 class가 통째로
사라집니다. 그러면 debug build는 정상인데 release build에서만 서버 응답이 조용히 기본값(`0`,
`false`)으로 파싱됩니다. `proguard-rules.pro`의 규칙은 `@SerializedName`을 기준으로 class를
찾으므로 DTO를 추가해도 규칙은 고치지 않아도 되지만, annotation을 빼먹으면 그 DTO만 조용히
사라집니다. `assembleRelease`에 붙은 `verifyReleaseJsonKeys` task가 packaging된 dex에서 JSON key
존재를 확인하므로, 이 검증이 실패하면 규칙이나 annotation을 점검하세요.

HTTP body logging은 붙이지 않습니다. 이 채널로 얼굴 이미지가 오가므로 logcat에 남기면 개인정보가
단말에 평문으로 쌓입니다. 통신을 봐야 할 때만 debug build에 일시적으로 추가하고 되돌립니다.

## 5. 작업 완료 전 검증

JDK를 명시해야 한다면 macOS 기준으로 다음과 같이 실행할 수 있습니다.

```bash
env JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home" \
  ./gradlew :engine-core:test \
  :app:testDebugUnitTest \
  :app:lintDebug \
  :app:assembleDebug \
  :app:assembleRelease
```

최소 실장비 확인 항목:

- Android Studio `app` Run configuration으로 설치·실행
- 앨범 이미지 회전 보정, 단일 얼굴 검출, 150px crop
- 전면 camera 방향과 원형 guide 정렬, 화면 비율이 다른 장비에서 preview 여백·상단 UI 침범 여부
- 설정에서 "보정 초기화 후 자동 보정"을 누른 뒤 촬영 화면에서 방향이 스스로 맞춰지고, 재시작 후에도 그 값이 유지되는지 확인
- `↻` 버튼으로 0/90/180/270도를 모두 거치면서 화면 방향과 앨범 저장본의 방향이 계속 일치하는지 확인. 저장본은 SDK가 받은 `InputImage`에서 만들어지므로 이 일치가 곧 SDK 입력이 맞다는 증거입니다
- 가이드 원 위 배너의 안내 문구·`FaceResultCode`와 하단 수치 패널의 `실측값 / 기준값`이 서로 같은 판정을 가리키는지 확인
- 설정의 "판정 threshold"와 "이 값으로 CUSTOM 편집"으로 값을 바꾼 뒤 Mode를 다시 선택하면 촬영 화면의 기준값이 따라 바뀌는지 확인
- 앨범 저장 버튼(API 28 이하 권한 요청 포함)과 저장된 파일 확인. 촬영 1회에 `liveness1`~`liveness4` + `compare_image_b` + `compare_image_a` 6장이 남는지, `image_b`가 `liveness4`의 얼굴과 같은지 확인
- 자동 촬영의 연속 frame 조건과 중복 촬영 방지
- Client/Server Mode 전환 시 초기화 및 오류 표시
- 실제 Face Server를 상대로 한 `/compare`, `/liveness/multiframe/v2` 성공·실패 응답
- background/foreground 및 camera 권한 거부 후 복구
- ARM32/ARM64 ABI별 debug/release APK

성능 변경은 cold init, warm init, first inference, steady-state FPS, CPU, RAM, thermal을 같은 장비·SDK·model 조건에서 비교합니다. Debug APK 크기만으로 배포 용량을 판단하지 않습니다.

**Server Mode는 release build로도 확인해야 합니다.** R8이 응답 DTO를 지워도 debug build에서는
드러나지 않습니다. `assembleRelease`가 `verifyReleaseJsonKeys`로 dex를 검사하지만, 실제 서버 응답을
받아 값이 채워지는지는 signing한 release APK로 한 번 확인하세요.

**얼굴 비교는 계측 test로 확인합니다.** 결과가 화면에 나오려면 카메라 앞에 사람이 있어야 해서
수동 확인이 어렵습니다. `FaceCompareInstrumentedTest`가 app에 동봉된 warm-up 얼굴 image로
`ExtractFeature`와 `ComputeDistance`를 직접 호출하므로, 장비를 연결하고 아래를 실행하면 됩니다.

```bash
./gradlew :app:connectedDebugAndroidTest
```

Gradle 실행기가 network를 막는 환경에서는 test APK를 직접 돌립니다.

```bash
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
adb install -r app/build/outputs/apk/debug/app-arm64-v8a-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w \
  -e class com.alchera.facesdk.device.engine.FaceCompareInstrumentedTest \
  com.alchera.facesdk.device.sample.debug.test/androidx.test.runner.AndroidJUnitRunner
```

이 test는 같은 얼굴끼리의 거리가 0인지만 봅니다. 다른 사람을 구분하는지는 얼굴 image 두 장이
필요해 자동화하지 않았으므로, threshold를 조정할 때는 고객 데이터로 직접 확인하세요.

## 5-1. 검출이 안 될 때의 진단

`adb logcat -s FaceSdkSample`로 frame pipeline 요약을 봅니다. 어떤 구간에서 막혔는지 구분하는
방법은 README의 "얼굴이 검출되지 않을 때 확인하는 log"에 정리했습니다.

추론 자체가 느릴 때는 요약 log 대괄호 안의 단계 분해(`[input= detect= landmark= mask= quality= fasQuality= liveness=]`)를 봅니다. 각 단계는 별도의 SDK 호출이라 어느 extension이 비용을 쓰는지 바로 드러납니다. 값은 `DetectionReport.stages`(`InferenceStages`)에 담기고, 새 SDK 호출을 추가하면 여기에도 단계를 추가하세요.

계측은 `app/.../diagnostics/FramePipelineTrace.kt` 한 곳에 모아 두었습니다. 새 단계를 추가할 때는
frame마다 log를 남기지 말고 이 class에 counter를 추가하세요. 요약은 1초에 한 줄로 제한되고,
frame 단위 log는 `setprop log.tag.FaceSdkSample VERBOSE`로만 켜집니다. 30fps에서 무조건 남기는
log는 logcat을 덮을 뿐 아니라 문자열 할당으로 GC를 유발해 추론 FPS 자체를 떨어뜨립니다.

## 6. API 및 배포 주의사항

- 기존 모바일용 `FaceSdkPro.aar` API는 이 repository에서 수정하지 않습니다.
- `engine-core`의 public class, method, enum, constructor 변경은 고객 코드의 source/binary compatibility에 영향을 줄 수 있습니다.
- public API를 제거하거나 이름을 바꿔야 한다면 deprecation 기간과 migration 예시를 먼저 준비합니다.
- model, license, 고객 endpoint, 인증정보, keystore는 commit하지 않습니다.
- Release APK는 고객사 keystore로 signing하고 실제 대상 장비에서 확인합니다.
- 배포 용량은 APK 크기만 보지 말고 설치 후 `files/facesdk/models`와 추출된 `lib/`까지 더해서 봅니다. README의 "용량"에 실측값과 줄일 수 있는 항목을 정리해 두었습니다.

Commit/PR에는 변경 목적, 영향받는 lifecycle 단계, 검증한 ABI/API level, 하위 호환성 영향, 확인하지 못한 실장비 리스크를 기록합니다.

## 7. 현재 남은 우선 작업

1. 실제 Face Server를 상대로 한 응답 검증과 인증·retry·개인정보 처리 규격 확정
2. Client Mode `faceMatchThreshold`(0.3338)를 고객 데이터로 검증. 현재 값은 wrapper의 얼굴 대 얼굴 기본값을 그대로 쓴 것이라 오인식/오거부 비율을 실제 모집단으로 확인하지 못했습니다
3. ARM32/ARM64 IoT 장비의 cold/warm 성능 측정
4. Camera HAL별 rotation, mirror, YUV stride 검증. 자동 보정이 실패하는 장비가 있는지, `Nv21PlaneCopy`의 벌크 경로가 특이한 stride에서도 맞는지 실장비로 확인
5. 장시간 반복 실행의 native memory 및 thermal 검증
6. Release signing, Baseline Profile, Macrobenchmark 검토

Server 요청 형식은 Lite sample에서 그대로 옮겼지만 실제 서버 응답으로 검증하지 못했고, 고객별 matching threshold도 현재 제공된 정보만으로는 확정할 수 없습니다.

`ALCFaceValidation.extractFaceStatus`의 최대 크기 판정은 높이 검사와 폭 검사를 `||`로 묶습니다. 이 sample은 동작을 맞추기 위해 그대로 옮겼지만, 그 결과 폭 또는 높이 한쪽만 초과한 얼굴은 "너무 가까움"으로 걸리지 않습니다. SDK 팀에 의도된 동작인지 확인이 필요하며, 더 엄격한 기준이 필요하면 `FaceValidationEvaluator.evaluate`의 해당 줄을 `&&`로 바꾸면 됩니다.
