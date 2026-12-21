# Local M01 model setup

This debug harness requires the approved EfficientDet-Lite0 int8 version 1 artifact at `app/src/debug/assets/efficientdet_lite0_int8.tflite`. The path is ignored by Git; no model download occurs in Gradle or app code. After explicit artifact approval, obtain it from:

`https://storage.googleapis.com/mediapipe-models/object_detector/efficientdet_lite0/int8/1/efficientdet_lite0.tflite`

Expected bytes: 4,602,795. Expected SHA-256: `0720bf247bd76e6594ea28fa9c6f7c5242be774818997dbbeffc4da460c723bb`. Verify the actual hash before local build/use. The model's public APK redistribution terms remain unverified, so do not publish an APK containing it.
