# Farhand

Control the media playing on one Android device from another, signed in to the same Google account.
Android 10+, no root.

v1: Google sign-in, device list with online status, play / pause / next / previous / seek, now playing.

## Firebase setup (once)

1. Create a project at https://console.firebase.google.com. The free Spark plan is enough for v1.
2. Add an Android app with package name `dev.mediaremote.app` and your debug SHA-1. To print it:
   `keytool -list -v -keystore ~/.android/debug.keystore -alias androiddebugkey -storepass android`
3. Authentication → Sign-in method → enable **Google**.
4. Firestore Database → create a database in production mode.
5. Project settings → download `google-services.json` into `app/`. Do this **after** step 3,
   otherwise the file has no web client and sign-in fails. The file is git-ignored.
6. Publish the security rules: `firebase login`, then
   `firebase deploy --only firestore:rules --project farhand-7cea5`

## Build and install

    ./gradlew assembleDebug
    adb devices
    adb -s <serial> install -r app/build/outputs/apk/debug/app-debug.apk

On each device you want to control, open **Set up this device**, grant the permissions, and turn on
**Allow control of this device**.

## How it works

- The controller writes to `users/{uid}/devices/{id}/commands`. `CommandService` on the target listens,
  runs the command through `MediaSessions`, and writes the result back.
- The target writes what is playing to `devices/{id}/state/current`.
- Commands are sent in a transaction, so they fail when the controller is offline instead of being queued.
  The target also skips commands older than 60 seconds.
- A device can only be controlled while its ongoing notification is showing.
