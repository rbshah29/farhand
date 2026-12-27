# Farhand

Control the media playing on one Android device from another, signed in to the same Google account.
Android 10+, no root.

- Google sign-in, device list with online status
- Play / pause / next / previous, with title, album art and a draggable seek bar
- Pick which media app to control when several are open
- Speed, shuffle, repeat, like and the app's own buttons, where the media app offers them to other apps
- Volume and mute (the volume keys work while a remote is open), battery level, sleep timer
- Player in the notification shade and on the lock screen, home screen widget, Quick Settings tile
- Rename devices
- Find device: rings at full alarm volume for up to a minute, even on silent

## Firebase setup (once)

1. Create a project at https://console.firebase.google.com. The free Spark plan is enough.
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
- The target writes what is playing, volume and battery to `devices/{id}/state/current`, and a small album
  image to `devices/{id}/state/artwork`. Neither needs Firebase Storage, which requires the Blaze plan.
- With **Stay reachable while asleep** on, the target holds a partial wake lock so commands arrive with the
  screen off. It needs the battery exemption and uses more power. FCM would be lighter but needs Cloud Functions.
- On the controller, `RemoteService` mirrors the target as a media session, which is what puts the player on
  the lock screen. It stops after 15 minutes without playback. `MediaSessions` ignores that session, otherwise
  two devices that control each other would loop.
- The widget and tile act on the device you opened last. The widget is live while `RemoteService` runs;
  otherwise it updates after a tap and about every 30 minutes.
- A device keeps its entry when the app is reinstalled, unless the build is signed with a different key. Each
  device clears its own old random-ID entries; offline ones can also be removed from the device list.
- Install the same version on every device. Older versions reject commands they don't know.
- Commands are sent in a transaction, so they fail when the controller is offline instead of being queued.
  The target also skips commands older than 60 seconds.
- A device can only be controlled while its ongoing notification is showing.

## Tests

    ./gradlew testDebugUnitTest

`CommandExecutorTest` runs on a device. It changes the volume and rings briefly. `connectedDebugAndroidTest`
uses every connected device, so set `ANDROID_SERIAL` to choose one.
