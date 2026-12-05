# UPIK

개인용 Android 사진 보정 앱 (개발 중)

## 화질 개선 구성 (2단계)

| 단계 | 버튼 | 처리 | 코드 |
|---|---|---|---|
| 1. 기본 보정 | 기본 보정 | 화이트밸런스(Gray World) → 노이즈 제거(Bilateral) → CLAHE(Lab의 L 채널) → 언샤프 마스크 | `enhance/ClassicEnhancer.kt` |
| 2. AI 업스케일 | AI 2배 | Real-ESRGAN `realesr-general-x4v3` (TFLite, GPU 우선) → 톤 보정(WB + CLAHE) | `enhance/AiUpscaler.kt`, `enhance/TiledUpscaler.kt` |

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
