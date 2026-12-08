# Stride — Minimal Android Step Tracker

A native Android step tracker built with Kotlin and Jetpack Compose. It is designed for personal installation, local storage, and no advertising or account requirement.

## Features

- Automatic all-day tracking from the phone's hardware `TYPE_STEP_COUNTER` sensor while the health foreground service is running.
- Local Room database for daily totals, hourly totals, sensor checkpoints, and app settings.
- One-time import of existing Stride SharedPreferences history/settings into Room on upgrade. Room is the durable source of truth; SharedPreferences is kept as a compatibility mirror for the existing UI/settings migration path.
- Midnight and hour-boundary allocation: when the cumulative sensor reports a delta after an interval that crossed a date/hour boundary, Stride apportions the delta by elapsed time across the local-hour buckets. Android does not provide a timestamp for each individual step through `TYPE_STEP_COUNTER`, so this split is an estimate rather than exact step timing. The allocated sum is kept equal to the sensor delta.
- Reboot baseline handling: a lower cumulative sensor value resets the sensor baseline instead of creating negative steps.
- Optional Health Connect read integration for `StepsRecord`: user permission is requested explicitly, and selected-day totals/hourly buckets are shown separately from Stride's direct phone-sensor totals to avoid double-counting.
- Daily calendar history, hourly activity chart, weekly/monthly summaries, configurable daily goal, dark mode, and configurable milestone notifications.
- No `INTERNET` permission, ads SDK, analytics SDK, account, or cloud upload.

## Health Connect behavior

Stride requests only read access to Health Connect step records. The user can deny or revoke this permission at any time. Health Connect totals are presented as a separate source; Stride never adds them to the phone sensor totals. On devices where Health Connect is unavailable or needs an update, the app continues to use the phone sensor if available. Health Connect history may be limited by the permissions granted by the user/provider.

## Step timing accuracy

The Android step-counter sensor reports a cumulative count, not the time of every step. Stride stores the wall-clock time associated with each sensor callback. If a later callback spans midnight or an hour boundary, the difference is distributed proportionally by elapsed time into each local-hour bucket. This substantially improves date attribution over assigning the entire delta to the final callback's day, but it cannot reconstruct the exact distribution of individual steps during a long callback gap. A device reboot resets the cumulative sensor baseline; steps that occurred after the last callback but before reboot cannot be recovered from this sensor alone.

## Build requirements

- Android Studio Ladybug or newer
- JDK 17
- Android SDK Platform 35 and Build Tools 35.x
- Gradle 8.9 (Android Gradle Plugin 8.7.3)
- A phone with a hardware step-counter sensor for direct sensor tracking

The repository includes the Gradle wrapper properties but not the wrapper JAR. The GitHub Actions workflow installs Gradle 8.9 directly and runs `gradle assembleDebug`.

### Build locally

From the `StrideAndroid` project root:

```powershell
gradle wrapper --gradle-version 8.9
.\gradlew.bat assembleDebug
```

The debug APK is at `app/build/outputs/apk/debug/app-debug.apk`.

### Build with GitHub Actions

1. Upload the contents of this project folder to the repository root, including `.github`.
2. Open **Actions** and run **Build Stride APK**, or push to `main` / `master`.
3. Download the `stride-debug-apk` artifact from the completed run.
4. Extract and install `app-debug.apk` on your phone.

## Permissions

- Physical activity (`ACTIVITY_RECOGNITION`) for the phone's step sensor.
- Notifications (optional, for milestone alerts).
- Health Connect read steps permission (optional, requested only when the user connects Health Connect).
- Android health foreground-service permissions for ongoing direct sensor tracking.

## Limitations

- Step history begins when tracking is first enabled. The app cannot reconstruct steps from before its initial sensor baseline unless they are available from Health Connect and permission is granted.
- `TYPE_STEP_COUNTER` is not an exact event log. Hourly and midnight splits across callback gaps are proportional estimates.
- Reboot resets the hardware cumulative counter. The app resets its baseline safely but cannot recover unreported pre-reboot steps.
- Clearing app data or uninstalling the app deletes local Room history.
- Distance and calorie values are rough estimates, not medical measurements.
- The APK is a debug build for personal installation, not a Play Store-signed release.

## CSV export

CSV export is intentionally not included.

## Build verification status

This source package has been updated, but an Android Gradle build has not been run in this environment. Run the included GitHub Actions workflow and confirm that `assembleDebug` succeeds before installing the APK.


## App icon

The Stride launcher icon is included at `app/src/main/res/mipmap-nodpi/ic_launcher.png` and is referenced by both the `android:icon` and `android:roundIcon` manifest attributes.

## Latest package

This source package is version 1.3.0 (versionCode 4). It retains the Android Gradle Plugin 8.9.1, Gradle 8.11.1, and compile SDK 36 configuration required by the Health Connect 1.1.0 dependency.
