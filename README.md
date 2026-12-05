# UPIK

개인용 Android 사진 보정 앱 (개발 중)

## 화질 개선 구성 (2단계)

| 단계 | 버튼 | 처리 | 코드 |
|---|---|---|---|
| 1. 기본 보정 | 기본 보정 | 화이트밸런스(Gray World) → 노이즈 제거(Bilateral) → CLAHE(Lab의 L 채널) → 언샤프 마스크 | `enhance/ClassicEnhancer.kt` |
| 2. AI 업스케일 | AI 2배 | Real-ESRGAN `realesr-general-x4v3` (TFLite, GPU 우선) → 톤 보정(WB + CLAHE) | `enhance/AiUpscaler.kt`, `enhance/TiledUpscaler.kt` |

## 비율 확장 (캔버스 확장 / 아웃페인팅)

원본을 자르지 않고 목표 비율(1:1, 4:5, 3:4, 9:16, 16:9)에 맞게 모자란 부분을 채웁니다.
가로로 긴 사진을 1:1로 맞추면 위·아래를, 세로로 긴 사진이면 좌·우를 채웁니다. 코드는 `enhance/CanvasExtender.kt`에 있습니다.

| 모드 | 방식 |
|---|---|
| 색 이어 붙이기 (기본) | 가장자리 띠(12%) 안에서만 거울 반사한 뒤 바깥으로 갈수록 강하게 블러 처리합니다. 하늘·잔디·벽 같은 색이 자연스럽게 이어지고, 사진 안쪽의 사물이 비쳐 나오지 않습니다. |
| 흐린 배경 | 원본을 꽉 차게 키워 블러 처리하고 어둡게 만든 배경 위에 원본을 올립니다 (인스타그램 스타일). |

![비교](docs/canvas_extend_demo.png)

> 가장자리에 사물이 걸쳐 있는 사진(잘린 사람, 건물 등)에서 그 형태까지 그려 넣으려면 AI 아웃페인팅(LaMa 등)이 필요합니다. 다음 단계로 같은 TFLite 구조에 붙일 수 있습니다.

버튼은 직전 결과에 이어서 적용됩니다. 예: 비율 확장 → AI 2배. 새 사진을 고르면 처음부터 다시 시작합니다.

### 해상도: 2배

- 모델 자체는 **x4** 모델입니다. 모바일에서 쓸 만한 경량 Real-ESRGAN은 x4만 있습니다.
- 타일마다 4배로 만든 뒤 2×2 박스 평균으로 줄여서 최종 결과는 **가로·세로 각 2배(픽셀 수 4배)**가 됩니다.
  4배로 키운 뒤 줄이면 x2 모델로 바로 2배를 만들 때보다 결과가 더 깨끗한 편입니다.
- 배율은 `AiUpscaler.create(targetScale = …)`로 1, 2, 4 중에서 바꿀 수 있습니다.
- 입력이 4MP(`maxInputPixels`)를 넘으면 먼저 줄입니다. 2배 결과는 최대 16MP 정도입니다.

### 모델 준비

```bash
pip install torch onnx onnx2tf tensorflow onnx-graphsurgeon sng4onnx onnxsim
python scripts/convert_realesrgan.py --tile 128
cp build/realesrgan/tflite/realesrgan_x4_float32.tflite app/src/main/assets/realesrgan_x4.tflite
```

### 빌드 / 테스트

Android Studio에서 열거나 `./gradlew assembleDebug`, `./gradlew test`로 빌드하고 테스트합니다.
