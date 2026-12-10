# MoveKaki PoseCam (starter)

One screen: camera preview, YOLO11-Pose running on every frame, the 17-keypoint skeleton drawn
over the video, and two exercise modes you pick at the bottom:

- **Shoulder raise** (default): rep counter with a 1.5 s hold, arm angle, and form messages
  ("Keep shoulders level!", "Hold steady: 0.8s", ...). Ported from the team's Python script.
- **Knee angles**: live left/right knee angles.

Front and back camera, a button to hide the skeleton, and a Reset button for the rep count.

Stack: Kotlin, Jetpack Compose, CameraX, LiteRT (TensorFlow Lite).

## Open and run (Android Studio)

1. Unzip, then in Android Studio choose **File > Open** and pick the `MoveKakiPoseCam` folder.
2. Let Gradle sync. If Studio offers to upgrade the Android Gradle Plugin or libraries, it is
   fine to accept.
3. The stock test model is already at `app/src/main/assets/pose.tflite`, so it runs as is.
4. Plug in an Android phone (Android 8.0+, USB debugging on) and press **Run**.
   An emulator works too but its camera is fake, so use a real phone for testing poses.
5. Allow camera access. Stand back so your whole body is in frame.

The panel at the top shows reps and form messages (or knee angles, 180° = straight leg), the person confidence,
the inference time per frame and what model was loaded (input size and output shape).
If the model is missing or broken, the panel says so in red instead of crashing.

## The model contract (agree on this with whoever trains the model)

The app expects **one file**: `app/src/main/assets/pose.tflite`.

| Thing | What the app expects |
|---|---|
| Architecture | Ultralytics YOLO11-Pose (any size: n/s/m), or YOLOv8-Pose |
| Classes | 1 class (person) |
| Keypoints | 17, in COCO order (nose, eyes, ears, shoulders, elbows, wrists, hips, knees, ankles) with visibility, i.e. `kpt_shape: [17, 3]` |
| Format | `.tflite` exported with `yolo export ... format=tflite` |
| Input | Read from the file automatically. Any square size works (640 default; 320 is faster). Both NCHW `[1,3,640,640]` (Ultralytics 8.4+) and NHWC `[1,640,640,3]` (older Ultralytics) are handled |
| Precision | float32 (the default export). Recommended for now |
| NMS | Leave it off (the default). Output is `[1, 56, 8400]` for 640 input |

What the app does with it (`PoseDetector.kt`):

- **Pre-processing:** the upright camera frame is letterboxed to the model input size
  (scaled to fit, padded with gray 114, like Ultralytics), converted to RGB, values 0..1,
  in whatever layout the model's input asks for.
- **Output parsing (default export):** shape `[1, 56, N]`. For each of the N candidates:
  `cx, cy, w, h, conf`, then 17 × `(x, y, visibility)`. Coordinates come out normalized 0..1 to
  the input size in a tflite export; the app also handles pixel coordinates.
- It keeps the **single most confident person** (above 0.35). That fits home physio with one
  user in front of the camera. Keypoints under 0.5 visibility are not drawn or used for angles.

### Things that WOULD break the app (tell the app side first)

- Changing the number or order of keypoints (for example adding foot points, or a custom set).
  The parser, skeleton and angles all assume COCO-17.
- Training with more than one class.
- Exporting to a different format (ONNX, NCNN, etc.) instead of `.tflite`.

Anything else (model size, input size, more training data, quantization) is a drop-in swap.

## Test now with the stock model

`app/src/main/assets/pose.tflite` is the stock **yolo11n-pose** (trained on COCO by
Ultralytics), exported with Ultralytics 8.4.231 at `imgsz=320` (faster on mid-range phones).
Its input is `[1, 3, 320, 320]` float32 and its output `[1, 56, 2100]`. It was checked on a test image with
the same pre-processing and parsing the app uses.

To make it yourself (Python 3.10+, **Linux or macOS**; on Windows use WSL or Google Colab,
because Ultralytics' tflite export does not run on Windows):

```bash
pip install ultralytics litert-torch ai-edge-litert
yolo export model=yolo11n-pose.pt format=tflite imgsz=320
```

That downloads `yolo11n-pose.pt` and creates `yolo11n-pose.tflite` next to it.
(Older Ultralytics versions put it at `yolo11n-pose_saved_model/yolo11n-pose_float32.tflite`
instead; that file works in the app too.) Copy it to `app/src/main/assets/pose.tflite`.

## Swap in your friend's trained model

1. Your friend exports their trained weights with the **same command**, just pointing at their file:

   ```bash
   yolo export model=runs/pose/train/weights/best.pt format=tflite imgsz=320
   ```

   320 is what the team chose for speed. 640 also works; the app reads the size from the file.

2. Take the `best.tflite` it creates, rename it to `pose.tflite`, and replace the file in
   `app/src/main/assets/`.
3. Run the app again. The panel shows the loaded input size and output shape, so you can check
   it picked up the new model.

## Where the friend's ShoulderRaiseAnalyzer code went

The original `ShoulderRaiseAnalyzer.kt` did three jobs: run the model, count reps, and talk to
CameraX. Here they are split so a new model or a new exercise only touches one file:

| Original | Now |
|---|---|
| Load model, resize, run, find best person | `PoseDetector.kt` (shared by every exercise) |
| Angles, thresholds, hold timer, rep count, form messages | `ShoulderRaiseCounter.kt` (same thresholds: rest 35°, target 85°, hold 1.5 s, tilt 0.12) |
| `ImageAnalysis.Analyzer` + `RehabState` callback | `analyzeFrame()` in `MainActivity.kt`, results shown in the top panel |
| `yolo11n-pose.tflite` | `pose.tflite` |
| `tensorflow-lite:2.16.1` + support lib | `litert:2.3.0` (the same Interpreter API, newer runtime) |

Changes from the original, and why:

- **Input layout.** The original packs pixels as `[1, 320, 320, 3]`. Current Ultralytics exports
  expect `[1, 3, 320, 320]`. Both have the same byte size, so the wrong one runs without an error
  but gives garbage keypoints. `PoseDetector` checks the model and packs the right way.
- **Letterbox instead of stretching** the frame to a square, which is how YOLO was trained, so
  keypoints are more accurate. Angles are corrected for the frame's aspect ratio.
- **Hold timer resets** if the arm drops below 85° before the 1.5 s hold finishes. In the
  original the timer kept running, so a wobble could still count as a rep.
- **No mirroring of the frame** before inference. Only the drawing is mirrored for the front
  camera. The rep count uses the larger of both arms, so this does not change the result.
- The person threshold is 0.35 instead of 0.5, so elderly users in dim rooms are picked up
  more easily. Change `CONF_THRESHOLD` in `PoseDetector.kt` if needed.

## Adding another exercise

Copy `ShoulderRaiseCounter.kt`, change the keypoints and thresholds, add an entry to the
`Exercise` enum in `MainActivity.kt`, and call your counter in `analyzeFrame()`.

## Where things are

```
app/src/main/java/com/movekaki/posecam/
  MainActivity.kt   camera permission, CameraX preview + analysis, overlay drawing, angle panel
  PoseDetector.kt   loads pose.tflite, letterbox pre-processing, runs LiteRT, parses output
  Pose.kt           COCO keypoint indices, skeleton pairs, joint-angle maths (knee angle)
  ShoulderRaiseCounter.kt   shoulder raise reps, hold timer and form messages
app/src/main/assets/pose.tflite   the model
```

To show another joint angle, call `jointAngle(person, A, B, C, aspect)` from `Pose.kt` with the
three keypoints, for example `Coco.LEFT_SHOULDER, Coco.LEFT_ELBOW, Coco.LEFT_WRIST` for the elbow.

## Next steps (not in this starter)

- More exercises (e.g. sit-to-stand from the knee angle).
- GPU for speed. With LiteRT 2.x this means moving from `Interpreter` to the `CompiledModel` API.
- Saving per-session numbers (angles, reps) for the database and website.

## Notes

- Versions: AGP 8.13.0, Gradle 8.13, Kotlin 2.2.20, Compose BOM 2025.09.00, CameraX 1.5.0,
  LiteRT 2.3.0. Accepting newer versions that Studio suggests is fine.
- This project was written without an Android SDK available, so it has not been compiled yet.
  If the first Gradle sync or build shows an error, paste it back and it will be fixed.
- If `org.tensorflow.lite.Interpreter` is ever reported missing with LiteRT 2.x, the fallback is
  porting `PoseDetector.kt` to LiteRT's `CompiledModel` API; the rest of the app stays the same.
- The stock YOLO11 weights and Ultralytics are AGPL-3.0 licensed. Fine for a student project;
  check the licence before any commercial release.
