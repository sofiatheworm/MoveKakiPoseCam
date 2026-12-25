# MoveKaki PoseCam

MoveKaki is an Android rehabilitation and movement game for patients, physiotherapists,
and family members. It uses the phone camera and a YOLO pose model to count exercise
repetitions, provide form feedback, track sessions, and turn rehabilitation into a
rowing race.

The app supports English, Malay, Mandarin, and Tamil, and can run in demo mode without
a camera or pose model.

## Features

- **Two built-in exercises**
  - Shoulder raise: shoulder-level form check, arm angle, hold timer, and rep counting
  - Seated knee extension: side-view knee angle, upright-posture check, hold timer, and
    rep counting
- **Physio-configured exercises**
  - Loads the patient's assigned exercises and settings from Firebase
  - Uses angle, hold-time, pace, target-range, side, and correction rules from Firestore
  - Supports custom exercises without a separate Android analyser for each exercise
- **Movement games**
  - One-person and two-person rowing games
  - Optional two-phone family race using a room code
  - One-leg balance game with a book-on-the-head challenge
- **Progress and account support**
  - Local session history and streak tracking
  - Firebase Authentication and Firestore session sync
  - Physiotherapist exercise plans and patient-specific rep targets
  - EQ-5D questionnaire and patient progress views
- **Kaki pet**
  - A virtual otter that gains or loses fullness and happiness
  - Earned food and session rewards
- **Accessibility**
  - Spoken exercise instructions and feedback
  - Multiple languages
  - Front and back cameras
  - Portrait and landscape layouts
  - Optional tracking-number overlay for tuning

## Technology

- Kotlin 2.4.21
- Jetpack Compose with Material 3
- Android Gradle Plugin 8.13.0 / Gradle 8.13
- CameraX 1.5.0
- LiteRT 2.3.0
- Firebase Authentication and Cloud Firestore
- YOLO11-Pose / YOLOv8-Pose TensorFlow Lite model

Minimum Android SDK: API 26 (Android 8.0). Compile and target SDK: 36.

## Open and run

1. Open the repository in Android Studio.
2. Allow Gradle to download and sync the project.
3. Confirm that `app/google-services.json` belongs to a Firebase project that has
   Authentication and Firestore enabled.
4. Use a real Android phone for camera testing.
5. Run the `app` configuration.
6. Allow camera access when prompted.

```bash
./gradlew assembleDebug
```

The debug APK is written to:

```text
app/build/outputs/apk/debug/app-debug.apk
```

For the fastest setup, the stock pose model is already included at
`app/src/main/assets/pose.tflite`.

## Firebase setup

The app supports Firebase-backed accounts and physiotherapy plans. It reads
`app/google-services.json` from the configured Firebase project.

Enable at least:

- Firebase Authentication
- Cloud Firestore

The app also expects Firestore documents matching the data classes in
`app/src/main/java/data/`. See `FirestoreModels.kt`, `Accounts.kt`, `CloudSync.kt`,
and `Repository.kt` for the implemented document and field names.

The repository includes a demo-friendly local state and demo mode. Demo mode can be
enabled in Settings to simulate movement and results when a camera or model is not
available.

## Using the app

1. Create or log in to an account, or select a family-player account.
2. Kaki's home screen shows the current exercise streak and assigned physiotherapist
   message.
3. Choose **Start Exercise**.
4. Choose one player, two players on the same phone, or a family race with another
   phone.
5. Follow the selected exercise instructions and position the full required joints in
   view.
6. Finish the target number of reps to see the result screen.
7. Session results award food, update the pet, update streaks, and sync to Firestore
   for patient accounts.

The balance game is available from the exercise picker and keeps the phone in landscape
TV-style mode.

## Pose model

The app loads one model from:

```text
app/src/main/assets/pose.tflite
```

The stock model is a YOLO11n-pose export with a 320 x 320 input and a
`[1, 56, 2100]`-style output. It is loaded and parsed by
`app/src/main/java/pose/PoseDetector.kt`.

### Model contract

| Setting | Requirement |
|---|---|
| Model format | TensorFlow Lite / LiteRT `.tflite` |
| Architecture | YOLO11-Pose or YOLOv8-Pose |
| Classes | One person class |
| Keypoints | 17 COCO keypoints in COCO order |
| Keypoint data | x, y, and visibility for each keypoint |
| Input | Float32 square image; channels-first or channels-last layout |
| Output | `[1, 56, N]` or `[1, N, 56]` |
| NMS | Not required in the exported model |

The detector supports both of these input layouts:

- `[1, 3, inputSize, inputSize]`
- `[1, inputSize, inputSize, 3]`

It letterboxes the upright camera frame, preserves aspect ratio, and handles normalized
or pixel-coordinate model outputs.

Changing keypoint count or order breaks the joint-angle logic. Export with a person-only
model and 17 COCO keypoints.

## Exporting a model

Ultralytics pose export can be run on Linux, macOS, or Google Colab. It is not
recommended on native Windows.

```bash
pip install ultralytics litert-torch ai-edge-litert
yolo export model=yolo11n-pose.pt format=tflite imgsz=320
```

Copy the exported `.tflite` file to:

```text
app/src/main/assets/pose.tflite
```

For a trained model:

```bash
yolo export model=runs/pose/train/weights/best.pt format=tflite imgsz=320
```

The app reads the input size and layout from the model at runtime.

## Main source layout

```text
app/src/main/java/
├── com/movekaki/posecam/
│   ├── AppState.kt                 App navigation and shared state
│   ├── KneeExtensionCounter.kt     Built-in knee rep counter
│   ├── ShoulderRaiseCounter.kt     Built-in shoulder rep counter
│   └── SessionRepository.kt        Local session storage
├── data/                           Models, Firebase, settings, and repositories
├── exercise/
│   ├── ExerciseAnalyzers.kt        Built-in analyser adapters
│   └── GeneralAnalyzer.kt          Database-configured exercise analyser
├── game/                           Rowing and balance game logic
├── i18n/                           English, Malay, Mandarin, and Tamil strings
├── pose/
│   ├── Person.kt                   COCO keypoints and person geometry
│   └── PoseDetector.kt             LiteRT model loading and inference
└── ui/
    ├── CameraFeed.kt               CameraX binding and frame processing
    ├── GameScreen.kt               Camera exercise and rowing race UI
    ├── HomeScreen.kt               Patient home and Kaki pet
    └── ...                         Other Compose screens
```

## Build configuration

Important app settings are in `app/build.gradle.kts`:

- `namespace`: `com.movekaki.posecam`
- `applicationId`: `com.movekaki.posecam`
- `compileSdk` / `targetSdk`: 36
- `minSdk`: 26
- Java target: 17
- `pose.tflite` is kept uncompressed so LiteRT can memory-map it

## Camera and pose notes

- Stand far enough away that all required joints are visible.
- Shoulder raises should face the phone.
- Knee extensions should be viewed side-on.
- The front camera is mirrored in the preview.
- The person detector keeps up to four people and the game then assigns the largest
  people left-to-right.
- Demo mode can be used to test the UI and session flow without a working camera or
  pose model.

## Training and licensing notes

YOLO pose weights and Ultralytics exports may be subject to AGPL-3.0. Check the applicable
model and Ultralytics licence before commercial use.
