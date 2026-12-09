# UPIK

개인용 Android 사진 보정 앱 · Kotlin + Jetpack Compose · minSdk 29 (Android 10+)

## 기능 (1단계)

| 도구 | 내용 |
|---|---|
| 사진 열기 | 폰 기본 갤러리 앱(삼성 갤러리 우선)에서 선택, 포토 피커도 가능, 갤러리에서 **공유 / 편집 → UPIK** |
| 필터 | 12종(필름·뽀얀·청량·크림·빈티지·시네마·무디·웜·쿨·비비드·흑백·흑백필름) + 강도, **`.cube` LUT 가져오기(내 필터)** |
| 조정 | 밝기 · 대비 · 채도 · 색온도 · 틴트 · 하이라이트 · 그림자 · 페이드 · 비네팅 |
| 화질 | **AI 화질 개선 ×2 / ×4** (Real-ESRGAN, 폰 안에서 처리, 결과 최대 4096px, 되돌리기) |
| 지우기 | **AI 지우개**: 지울 곳을 손가락으로 칠하면 주변 배경으로 채움 (MI-GAN, 폰 안에서 처리, 붓 크기, 한 획 취소, 되돌리기 최대 10번) |
| Strava | 내 활동을 골라 **기록(거리·페이스·시간) · 고도 그래프 · 심박 그래프 · 경로선** 스티커 생성, 사진 촬영 시각과 맞는 활동 자동 추천 |
| 그래프 | **페이스+심박 겹쳐 보기** (페이스 보라색 영역 + 심박 선, 설명 글자는 겹치지 않게 배치), 심박 선은 구간별 색 (파랑→초록→노랑→주황, **170 이상 빨강**), 처음엔 사진 가로 폭에 맞춤 |
| **기록 카드** | 첫 화면 → 기록 카드 만들기: Strava 활동(가민 → Strava 자동 동기화) 선택 → 사진 1~2장 + **페이스·심박** 페이지 + **인터벌 표**(유형·거리·시간·페이스·심박, 가장 빠른 랩 강조) 이미지를 자동 생성. 피드 4:5 / 스토리 9:16, 다크/라이트, 랩 유형 자동 추정 후 눌러서 수정, 사진 다듬기(편집기)로 보정 후 교체, 여러 장 저장·공유 |
| 지도 카드 | 기록 카드 첫 장: 어두운 지도 배경 + **주황색 경로**(출발·도착 표시), 오른쪽에 종목·날짜, 아래에 **고도(영역) + 심박(구간 색) + 페이스(보라)** 한 그래프와 고도 눈금, 지속 시간·거리·상승. 지도 타일: CARTO Dark Matter / © OpenStreetMap, 기기에 캐시 |
| 오늘 하루 운동 | 기록 카드 목록 맨 위: 오늘 한 운동을 모두 모아 한 카드로. 종목마다 **종목 · 이름 · 거리 · 시간 · 페이스**(러닝 /km, 라이딩 km/h, 수영 /100m, 거리 없는 운동은 시간만), 맨 아래 종목별 합계. 사진 1~2장 함께 가능 |
| 이전/이후 | 상단 **이전**(편집 한 단계 되돌리기) · **이후**(되돌린 것 다시 하기), 최대 30단계. 슬라이더·드래그는 손을 뗀 뒤 한 단계로 기록 |
| 태블릿 | 가로로 돌리면 사진은 왼쪽, 도구·세부설정은 오른쪽 넓은 패널 (세로는 기존처럼 아래) |
| 스티커 | **PNG/WebP 가져오기** (투명 여백 자동 제거, 보관함에 저장) · 드래그 이동 · 두 손가락 확대/회전 · 좌우 반전 · 삭제 |
| 자르기 | 인스타 비율 1:1 · 4:5 · 3:4 · 9:16(스토리) · 1.91:1, 프레임 드래그/핀치, 고르면 저장 크기 가로 1080 |
| 크기 (축소) | 인스타 가로 1080, 비율 5–100% 또는 긴 변 2048 / 1440 / 1080 / 720px |
| 저장 | JPG / PNG / WebP, 품질 조절, `Pictures/UPIK` 폴더, 저장 후 바로 공유 |
| 비교 | 상단 비교 버튼을 **길게 누르면** 원본 표시 |

## Strava 기록 스티커 설정 (처음 한 번)

1. [Strava API 설정](https://www.strava.com/settings/api)에서 앱 만들기 (2026년 6월부터 API 사용에 Strava 구독 필요)
   - Application Name: `UPIK` · Website: `https://github.com/yuchoi-bb/UPIK`
   - **Authorization Callback Domain: `localhost`**
2. UPIK → 스티커 → **Strava** → Client ID / Client Secret 입력 → 로그인(Strava 앱에서 승인)
3. 활동 선택 → 기록 / 고도 / 심박 / 경로, 색(흰색·검정) 선택 → **만들기**

- 개인용 "Single Player Mode" 앱이라 내 계정만 연결됩니다.
- 활동 데이터는 폰에 저장하지 않고 스티커를 만들 때만 불러옵니다. Client Secret과 토큰은 Android Keystore 키로 암호화해 저장합니다.

## 로드맵

| 단계 | 기능 | 기술 |
|---|---|---|
| 3 | 뷰티: 피부 보정, 잡티 제거(자동 / 터치 스팟) | MediaPipe Face Landmarker, 피부 마스크 + 엣지 보존 블러, OpenCV inpaint |
| 4 | 골격 변경: 얼굴(턱·눈·코), 몸(다리·허리), 리퀴파이 | Face / Pose Landmarker + 메시 워핑 |
| 5 | AI 스타일 | 방식 결정 필요 (온디바이스 TFLite vs Gemini API) |

## 설치와 자동 업데이트

push할 때마다 GitHub Actions가 테스트 → APK 빌드 → **GitHub Releases 게시**까지 합니다.

- 설치: [Releases](https://github.com/yuchoi-bb/UPIK/releases)에서 최신 `UPIK-x.y.z.apk`를 받아 설치
- 자동 업데이트: 앱을 실행하거나 백그라운드에서 다시 열 때 최신 Release를 확인(10분 간격)합니다.
  - 새 버전이 있으면 **자동으로 내려받고**, 다 받으면 시스템 설치 화면을 바로 엽니다.
  - 사진 편집 중이면 조용히 받아 두고, 다 받은 뒤에 묻습니다 (**건너뛰기** 가능 → 사진을 닫으면 다시 안내)
  - 편집 중이 아니면 건너뛸 수 없음 (다운로드 실패 시에만 닫기 가능)
  - 받은 APK는 SHA-256을 확인한 뒤 설치 화면으로 넘깁니다.
  - 정식 서명 빌드만 자동 업데이트됩니다. 임시 서명(`preview-N`) 빌드는 대상이 아닙니다.

### 서명 키

업데이트 설치가 되려면 모든 빌드가 같은 키로 서명돼야 합니다.

- 키는 `signing/upik-release.jks.gpg`에 **암호화**되어 저장소에 있고, CI가 Secret `UPIK_SIGNING_PASSPHRASE`로 복호화합니다.
- Secret이 없으면 임시 키로 빌드해서 `preview-N` 프리릴리스로만 올립니다. 이 빌드는 자동 업데이트 대상이 아닙니다.
- 등록: 저장소 **Settings → Secrets and variables → Actions → New repository secret**
  → Name `UPIK_SIGNING_PASSPHRASE`, Value = 패스프레이즈

## AI 화질 개선 모델

- `app/src/main/assets/models/realesr_general_x4v3_dn05_256.onnx`: Real-ESRGAN `realesr-general-x4v3`와 `-wdn-x4v3`를 denoise 0.5로 섞어(원본 기본값) ONNX(opset 17)로 변환
- 입력 256×256 타일(가장자리 24px 겹침) → ×4, ×2는 2×2 평균으로 줄여서 이어붙임
- 라이선스: Real-ESRGAN BSD-3-Clause, ONNX Runtime MIT (앱 첫 화면 → 오픈소스 라이선스)

## AI 지우개 모델

- `app/src/main/assets/models/migan_pipeline_v2.onnx`: MI-GAN 파이프라인 (Picsart AI Research). 입력 이미지 uint8 RGB + 마스크(255 유지 / 0 지움), 출력 uint8 RGB
- 칠한 곳 주변(여유 128px, 최소 512px 정사각형)만 잘라 모델에 넣고 결과를 원본에 다시 붙임 → 큰 사진도 나머지 화질 유지
- 라이선스: MI-GAN MIT (코드·가중치 모두)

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
