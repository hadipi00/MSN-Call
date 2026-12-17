# MSN Call

MSN Call is an Android telecommunications application that brings call handling, device tools, and communication features into one interface.

## Project structure

- `app/`: Android application source (Kotlin and Jetpack Compose).
- `gradle/`: Gradle wrapper and dependency version catalog.
- `metadata.json`: Project metadata.

## Requirements

- Android Studio with support for the Android Gradle Plugin configured by this project.
- JDK 11 or the JDK version required by the installed Android Gradle Plugin.
- Android SDK matching the project's compile SDK configuration.

## Build

1. Clone this repository.
2. Open the project root in Android Studio.
3. Allow Gradle sync to finish.
4. Select the `app` run configuration and build or run on a compatible Android device.

You can also build a debug APK from a terminal with:

```bash
./gradlew assembleDebug
```

On Windows:

```powershell
.\gradlew.bat assembleDebug
```

## Firebase configuration

The Android Firebase client configuration is stored in `app/google-services.json`. It identifies the Firebase project and is not a substitute for securing Firebase services. Configure Firebase Security Rules, App Check, API-key restrictions, and any backend authorization before production use. Never commit private service-account keys, signing keystores, or real environment secrets.

## Signing

Release signing expects credentials to be supplied through environment variables. Do not commit signing keys or passwords. Configure `KEYSTORE_PATH`, `STORE_PASSWORD`, and `KEY_PASSWORD` in your build environment before creating a signed release.

## License

This repository is publicly viewable but proprietary. See [LICENSE](LICENSE). Third-party dependencies and assets remain subject to their own licenses.

## Status

This repository contains the project source. A successful release build and runtime verification have not yet been confirmed.
