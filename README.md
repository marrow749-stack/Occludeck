# OccluDeck

Native Android image occlusion editor built with Kotlin and Jetpack Compose (Milestone 1).

## Features
- **Home**: OccluDeck branding, Android Photo Picker gallery selection, original image filename & EXIF-aware pixel dimension preview, project creation, and local saved projects list.
- **Image Editor**: Custom `Canvas` editor preserving original image aspect ratio and resolution, pinch-to-zoom & pan anchored around touch centroid, touch rectangular mask drawing, selection, moving, 4-corner resizing, color cycling, Undo/Redo, and Clear All.
- **Mask Management**: Editable image title, numbered mask list (`#1..#N`) with pixel bounds, individual selection, focus-in-editor, and deletion.
- **Offline Local Persistence**: Original image bytes and mask geometry (`project.json`) are saved atomically in app-private storage (`filesDir/projects/<id>/`). No network permissions, accounts, or external servers.

## Building & Running
1. Open the project root directory in **Android Studio** (JDK 17, Android SDK 35).
2. Let Android Studio sync Gradle (`gradle/libs.versions.toml` + `gradle/wrapper/gradle-wrapper.properties`).
3. Run unit tests (`./gradlew testDebugUnitTest`) or deploy the `:app` configuration to an Android 8.0+ (API 26+) device or emulator.
