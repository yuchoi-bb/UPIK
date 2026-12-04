# UPIK

개인용 Android 사진 보정 앱 · Kotlin + Jetpack Compose · minSdk 29 (Android 10+)

## 기능 (1단계)

| 도구 | 내용 |
|---|---|
| 사진 열기 | 갤러리 선택(포토 피커), 갤러리 앱에서 **공유 / 편집 → UPIK** |
| 필터 | 12종(필름·뽀얀·청량·크림·빈티지·시네마·무디·웜·쿨·비비드·흑백·흑백필름) + 강도, **`.cube` LUT 가져오기(내 필터)** |
| 조정 | 밝기 · 대비 · 채도 · 색온도 · 틴트 · 하이라이트 · 그림자 · 페이드 · 비네팅 |
| 스티커 | **PNG/WebP 가져오기** (투명 여백 자동 제거, 보관함에 저장) · 드래그 이동 · 두 손가락 확대/회전 · 좌우 반전 · 삭제 |
| 크기 (축소) | 비율 5–100% 또는 긴 변 2048 / 1440 / 1080 / 720px |
| 저장 | JPG / PNG / WebP, 품질 조절, `Pictures/UPIK` 폴더, 저장 후 바로 공유 |
| 비교 | 상단 비교 버튼을 **길게 누르면** 원본 표시 |

## 로드맵

| 단계 | 기능 | 기술 |
|---|---|---|
| 2 | **화질 개선 (AI 업스케일)** | Real-ESRGAN 경량 모델 + ONNX Runtime (온디바이스, 타일 처리) |
| 3 | 뷰티: 피부 보정, 잡티 제거(자동 / 터치 스팟) | MediaPipe Face Landmarker, 피부 마스크 + 엣지 보존 블러, OpenCV inpaint |
| 4 | 골격 변경: 얼굴(턱·눈·코), 몸(다리·허리), 리퀴파이 | Face / Pose Landmarker + 메시 워핑 |
| 5 | AI 스타일 | 방식 결정 필요 (온디바이스 TFLite vs Gemini API) |

## APK 설치

push할 때마다 GitHub Actions가 테스트를 돌리고 APK를 빌드합니다.

1. **Actions** 탭 → 최신 *Android CI* 실행 → **Artifacts**의 `UPIK-apk` 다운로드
2. zip을 풀고 APK 설치 (출처를 알 수 없는 앱 설치 허용 필요)

> CI는 실행할 때마다 임시 서명 키를 쓰기 때문에, 새 버전을 설치하기 전에 기존 앱을 지워야 합니다.
> 키를 고정하려면 저장소 Secret에 서명 키를 등록하는 설정이 필요합니다.

## 빌드

- Android Studio Ladybug 이상, JDK 17
- `./gradlew assembleRelease` → `app/build/outputs/apk/release/app-release.apk`
  (개인 사이드로드용: 최적화된 release 빌드를 debug 키로 서명)
- `./gradlew testReleaseUnitTest` → 색 처리, LUT 파서, 리사이즈, 스티커 좌표 단위 테스트

## 구조

```
app/src/main/java/com/yuchoi/upik/
├─ core/color    LUT, 필터 프리셋, 조정값 → LUT 하나로 합성(ColorPipeline), .cube 파서
├─ core/image    디코딩·저장(BitmapIO), 병렬 렌더링(ImageRenderer), 고품질 축소(BitmapOps)
├─ core/resize   축소 크기 계산
├─ data          스티커 보관함, 내 필터(.cube) 저장소
├─ editor        EditorState, EditorViewModel, 스티커 좌표계
└─ ui            Compose 화면: 캔버스, 도구 패널, 저장 다이얼로그
```

- 미리보기는 긴 변 1440px 축소본으로 실시간 렌더링하고, 저장할 때 편집 해상도로 다시 렌더링합니다.
- 필터와 조정값은 33³ LUT 하나로 합쳐서 픽셀당 한 번만 조회합니다. 처리는 행 단위로 나눠 병렬로 실행합니다.
- 편집 해상도는 긴 변 최대 4096px입니다. 12MP 사진은 원본 그대로, 50MP·200MP 사진은 메모리 보호를 위해 약 4080px로 불러옵니다.
- 저장소 권한은 필요 없습니다. 입력은 포토 피커·SAF, 출력은 MediaStore를 씁니다.
