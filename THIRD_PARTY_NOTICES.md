# Third-party components

| Component | Use | Licence |
|---|---|---|
| CLIP ViT-B/32 (OpenAI), ONNX export by Xenova | scene/object understanding, semantic search | MIT |
| MobileFaceNet / ArcFace "buffalo_s" recognition model (InsightFace, hosted by immich-app) | face matching | **InsightFace models: non-commercial research use only** (see below) |
| Google ML Kit (image labeling, face detection, text recognition), bundled | face detection, OCR, object labels | Google ML Kit Terms (proprietary, not open source) |
| ONNX Runtime | on-device inference | MIT |
| AndroidX, Jetpack Compose, Room, Material 3 | app framework | Apache-2.0 |
| Coil (incl. coil-video) | image and video thumbnails | Apache-2.0 |
| Inter typeface | UI font | SIL Open Font License 1.1 |

## Face model
The face-recognition model is **not part of this repository and is not redistributed by it**: the app downloads it directly from its
public host on first run. The InsightFace project publishes its pre-trained models for **non-commercial research purposes only**.
This app is free and non-commercial. If you want to use or redistribute it commercially, replace that model with one under a
permissive licence (the model name and hash are defined in `ml/ModelStore.kt` and `ml/Faces.kt`).

## ML Kit and F-Droid
Because ML Kit is proprietary, this app is not eligible for the main F-Droid repository until ML Kit is replaced with open-source
alternatives. APKs are published on GitHub Releases.
