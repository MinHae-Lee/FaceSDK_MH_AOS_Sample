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

## 2. 수정 위치 찾기

| 작업 | 주요 파일 |
|---|---|
| 화면·사용자 흐름 | `app/.../ui/DeviceSampleScreen.kt` |
| 화면 상태·비동기 처리 | `app/.../ui/DeviceSampleViewModel.kt` |
| SDK/JNI 호출 | `app/.../engine/AndroidFaceEngine.kt` |
| SDK instance 생명주기 | `app/.../engine/FaceEngineOwner.kt` |
| CameraX session | `app/.../camera/CameraSession.kt` |
| YUV → NV21 변환 | `app/.../camera/ImageProxyNv21.kt` |
| model 설치·검증·cache | `app/.../model/ModelStore.kt` |
| 공개 contract·설정 | `engine-core/.../FaceEngine.kt`, `SdkConfig.kt` |
| validation 정책 | `engine-core/.../FaceValidation.kt` |

UI 변경은 `app` 안에서 끝내고, Android/Compose와 무관한 contract 및 정책만 `engine-core`에 둡니다.

## 3. 반드시 유지할 SDK 규칙

1. `initialize()` 완료와 `READY` 상태를 확인한 뒤 inference를 호출합니다.
2. 같은 SDK instance의 native 호출은 동시에 실행하지 않습니다.
3. `FAILED` 또는 `CLOSED` instance는 재사용하지 않고 새 instance를 생성합니다.
4. `DETECTION + ATTRIBUTE`는 기본 기능으로 항상 초기화합니다.
5. `FEATURE + LIVENESS`는 Client Mode에서 model이 준비된 경우 추가합니다.
6. `ImageProxy` data는 별도 `ByteArray`로 복사한 뒤 반드시 `close()`합니다.
7. native result의 `null`, 빈 face list, `last_error`를 모두 확인하고 `EngineResult.Failure`로 변환합니다.
8. `Bitmap`, stream, native buffer의 소유권과 해제 시점을 변경할 때는 반복 실행으로 memory 증가 여부를 확인합니다.

UI에서 Initialize/Warm-up 버튼을 다시 노출하기보다는, 사용자가 Mode와 Config를 선택하면 `ViewModel`이 lifecycle을 순서대로 수행하도록 유지하는 것이 기본 방향입니다.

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
3. model manifest와 SHA-256을 갱신합니다.
4. clean install 후 최초 실행과 cache 재사용 실행을 각각 측정합니다.
5. ARM32/ARM64에서 initialization, warm-up, detection 결과를 비교합니다.

### 새로운 화면 또는 Mode 추가

화면 상태는 ViewModel이 소유하고 Composable에는 표현과 사용자 event 전달만 둡니다. 새로운 Mode가 SDK feature 구성을 바꾸면 기존 instance에 즉시 `Enable()`하지 말고, 명시적인 config snapshot으로 안전하게 reinitialize합니다.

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
- 전면 camera 방향과 원형 guide 정렬
- 자동 촬영의 연속 frame 조건과 중복 촬영 방지
- Client/Server Mode 전환 시 초기화 및 오류 표시
- background/foreground 및 camera 권한 거부 후 복구
- ARM32/ARM64 ABI별 debug/release APK

성능 변경은 cold init, warm init, first inference, steady-state FPS, CPU, RAM, thermal을 같은 장비·SDK·model 조건에서 비교합니다. Debug APK 크기만으로 배포 용량을 판단하지 않습니다.

## 6. API 및 배포 주의사항

- 기존 모바일용 `FaceSdkPro.aar` API는 이 repository에서 수정하지 않습니다.
- `engine-core`의 public class, method, enum, constructor 변경은 고객 코드의 source/binary compatibility에 영향을 줄 수 있습니다.
- public API를 제거하거나 이름을 바꿔야 한다면 deprecation 기간과 migration 예시를 먼저 준비합니다.
- model, license, 고객 endpoint, 인증정보, keystore는 commit하지 않습니다.
- Release APK는 고객사 keystore로 signing하고 실제 대상 장비에서 확인합니다.

Commit/PR에는 변경 목적, 영향받는 lifecycle 단계, 검증한 ABI/API level, 하위 호환성 영향, 확인하지 못한 실장비 리스크를 기록합니다.

## 7. 현재 남은 우선 작업

1. 기준 사진과 촬영 얼굴의 feature matching 및 threshold 정책 구현
2. Server Mode endpoint·인증·timeout/retry·개인정보 처리 규격 확정
3. ARM32/ARM64 IoT 장비의 cold/warm 성능 측정
4. Camera HAL별 rotation, mirror, YUV stride 검증
5. 장시간 반복 실행의 native memory 및 thermal 검증
6. Release signing, Baseline Profile, Macrobenchmark 검토

위 항목 중 Server 통신 규격과 고객별 matching threshold는 현재 제공된 정보만으로 확정할 수 없습니다.
