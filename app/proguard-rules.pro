# R8 is used for shrinking only: keep original names so crash stack traces stay readable.
-dontobfuscate

# ONNX Runtime calls back into its Java classes from native code.
-keep class ai.onnxruntime.** { *; }
