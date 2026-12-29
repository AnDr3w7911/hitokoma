# ONNX Runtime's native code looks its Java classes up by name. Its own rules only cover its telemetry.
-keep class ai.onnxruntime.** { *; }
