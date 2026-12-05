"""Real-ESRGAN (realesr-general-x4v3) → TFLite 변환 스크립트.

PC에서 한 번 실행해서 만든 모델을 app/src/main/assets/realesrgan_x4.tflite로 복사하면 된다.

    pip install torch onnx onnx2tf tensorflow onnx-graphsurgeon sng4onnx onnxsim
    python scripts/convert_realesrgan.py --tile 128

결과:
    build/realesrgan/realesrgan_x4.onnx                 (NCHW, 중간 산출물)
    build/realesrgan/tflite/realesrgan_x4_float32.tflite  (NHWC) ← 이 파일 사용
    build/realesrgan/tflite/realesrgan_x4_float16.tflite  (더 작지만 입출력은 float32)

--tile 값이 앱의 타일 크기가 된다. 값이 크면 타일 수가 줄어 빨라지지만 메모리를 더 쓴다.
GPU에서는 128~256을 권장한다.
"""
import argparse
import pathlib
import subprocess
import urllib.request

import torch
import torch.nn as nn
import torch.nn.functional as F

WEIGHTS_URL = (
    "https://github.com/xinntao/Real-ESRGAN/releases/download/v0.2.5.0/realesr-general-x4v3.pth"
)


class SRVGGNetCompact(nn.Module):
    """Real-ESRGAN의 경량 구조 (basicsr 의존성 없이 직접 정의)."""

    def __init__(self, num_feat=64, num_conv=32, upscale=4):
        super().__init__()
        self.upscale = upscale
        body = [nn.Conv2d(3, num_feat, 3, 1, 1), nn.PReLU(num_parameters=num_feat)]
        for _ in range(num_conv):
            body += [nn.Conv2d(num_feat, num_feat, 3, 1, 1), nn.PReLU(num_parameters=num_feat)]
        body.append(nn.Conv2d(num_feat, 3 * upscale * upscale, 3, 1, 1))
        self.body = nn.ModuleList(body)
        self.upsampler = nn.PixelShuffle(upscale)

    def forward(self, x):
        out = x
        for layer in self.body:
            out = layer(out)
        out = self.upsampler(out)
        return out + F.interpolate(x, scale_factor=self.upscale, mode="nearest")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--tile", type=int, default=128, help="모델 입력 크기(정사각형)")
    ap.add_argument("--out", default="build/realesrgan")
    args = ap.parse_args()

    out = pathlib.Path(args.out)
    out.mkdir(parents=True, exist_ok=True)
    pth = out / "realesr-general-x4v3.pth"
    if not pth.exists():
        print("가중치 다운로드:", WEIGHTS_URL)
        urllib.request.urlretrieve(WEIGHTS_URL, pth)

    ckpt = torch.load(pth, map_location="cpu")
    state = ckpt.get("params_ema") or ckpt.get("params") or ckpt
    model = SRVGGNetCompact()
    model.load_state_dict(state, strict=True)
    model.eval()

    onnx_path = out / "realesrgan_x4.onnx"
    dummy = torch.rand(1, 3, args.tile, args.tile)
    torch.onnx.export(model, dummy, onnx_path, input_names=["input"], output_names=["output"],
                      opset_version=17)
    print("ONNX 저장:", onnx_path)

    # onnx2tf가 NCHW → NHWC로 바꿔 준다 (앱은 NHWC float32 [0,1] 입력을 기대함).
    subprocess.run(["onnx2tf", "-i", str(onnx_path), "-o", str(out / "tflite")], check=True)
    print("완료:", out / "tflite")
    print("→ realesrgan_x4_float32.tflite (또는 float16)를 app/src/main/assets/realesrgan_x4.tflite로 복사")


if __name__ == "__main__":
    main()
