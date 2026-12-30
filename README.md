# Farhand

Control the media playing on one Android device from another, signed in to the same Google account.
Android 10+, no root.

- Choose what each device does: control others, be controlled, or both
- Dashboard with what is playing, cameras and the battery of every device on your account
- Google sign-in, device list with online status
- Light and dark mode, or follow the system, with an ink splat when it changes
- Play / pause / next / previous, with title, album art and a draggable seek bar
- Play or pause from each device's card, and pause every device at once
- Pick which media app to control when several are open
- Speed, shuffle, repeat, like and the app's own buttons, where the media app offers them to other apps
- Volume and mute (the volume keys work while a remote is open), battery level
- Sleep timer that can fade out, or wait for the current video or song to end
- Send a web link to another device from the Share menu
- Say a typed message out loud on the other device
- Alarm volume, and ring, vibrate or silent
- Pause the other device during phone calls and resume it afterwards
- Player in the notification shade and on the lock screen, home screen widget, Quick Settings tile
- Rename devices
- See which permissions are allowed or missing, in Settings
- Remote for Android TV and Google TV on the same Wi-Fi
- Use a device as a nanny or security camera, with live video, sound, recording, photos, zoom,
  night light and movement alerts
- Play a camera's recordings from another device, or save them to it
- Alerts when a device's battery reaches 15% or is fully charged
- Find device: rings at full alarm volume for up to a minute, even on silent, with an optional message and
  blinking flashlight

## What each device does

Farhand asks on first start, and you can change it in Settings, under **What this device does**.

| | Control other devices | Be controlled | Both |
|---|---|---|---|
| Dashboard, remotes, alerts, share menu, widget and tile | Yes | No | Yes |
| Can be controlled and used as a camera | No | Yes | Yes |

This decides what the app offers. It is not a lock: anyone who can open Settings on the device can change it.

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

On each device you want to control, open **Settings → Remote control**, grant the permissions, and turn on
**Allow control of this device**.

## TV remote

Works with Android TV and Google TV devices that have Google's Android TV Remote Service, which most do.
Samsung (Tizen), LG (webOS) and Roku TVs are not supported.

1. Turn the TV on and connect the phone to the same Wi-Fi.
2. Open **Devices**, tap **Add a TV** and choose it. If it isn't listed, type the IP address from the TV's network settings.
3. Enter the 6-character code shown on the TV.

Limits:

- Only works on the same Wi-Fi. TVs are stored on the phone and are not shared with your other devices.
- The power button can only turn the TV on if it stays on the network in standby.
- The Netflix, YouTube and Prime Video buttons need that app installed on the TV.
- Typing needs a text field selected on the TV, and some apps ignore it.
- The protocol is not officially documented, so a TV update can break it.

The phone's private key is created in Android Keystore and can't be exported. The app remembers the TV's
certificate and refuses any other device at that address. Nothing about TVs is sent to Firebase or logged.

To try it without a TV, use a Google TV emulator. Its remote service refuses `adb forward`, so redirect the
ports through the emulator, then pair with `10.0.2.2` from a phone emulator, or `127.0.0.1` from a USB phone:

    adb -s <tv> emu redir add tcp:6466:6466
    adb -s <tv> emu redir add tcp:6467:6467
    adb -s <phone> reverse tcp:6466 tcp:6466
    adb -s <phone> reverse tcp:6467 tcp:6467

The `reverse` lines are only for a USB phone. The protocol follows
[androidtvremote2](https://github.com/tronikos/androidtvremote2) (Apache 2.0); no code was copied.

## Camera

1. On the device that films, open Farhand once and allow the camera, microphone and black screen when asked. Keep it
   plugged in. **Remote start** is on by default; turn it off under **Settings → Use
   as camera** if you don't want it.
2. On the device that watches, open the camera device, choose the **Camera** tab and tap **Turn on camera**.
3. For alerts, turn on **Movement alerts** there, and allow running in the background.

**Record** saves video on the camera device in `Movies/Farhand`, whether or not anyone is watching. It is split into
10-minute files, about 0.7 GB an hour. The oldest are deleted after 10 GB, or when less than 2 GB of storage is free.

**Recordings**, below the camera, lists the videos on the camera device. Tap one to play it without copying it first, or
tap the arrow to save it to the device you are holding, in **Downloads**. Saving carries on in the background and
continues where it stopped if the connection drops. The camera can be off, but its device must be on standby and online.
Slide a recording left, or tap the bin, to delete it from the
camera device; **Undo** shows for five seconds, and saved copies stay. A recording is listed once it has finished. Farhand asks before saving over mobile data.

The camera films with the screen off. Sound, front camera, light, zoom and black screen can be switched from the
watching device. **Black** keeps the display on but black, for devices that need to stay awake. **Light** uses the flash,
or a warm screen if that camera has no flash. Black and the warm screen need **Allow screen control** once on the camera
device, and touching the screen ends them.

The photo button on the live video saves a picture on the watching device, in `Pictures/Farhand`.

Limits:

- Android blocks apps from starting the camera in the background, so Farhand waits on standby with a notification and
  the camera off. After a restart, open Farhand once on that device to put it back on standby. If Android stops the
  app, for example while updating Google Play services, it normally returns to standby by itself. If Android refuses,
  a notification there asks you to open Farhand.
- Android shows a green dot while the camera is in use. Farhand does not hide it.
- An alert says that something moved, but has no picture.
- Alerts come at most once a minute. The watching phone is also told when the camera is turned off or lost for three minutes.
- Video goes directly between the devices, so some mobile networks and strict firewalls block it. A relay fixes that:
  see below.
- Don't rely on it as the only way to keep a child or a home safe.

Video and sound use WebRTC, which always encrypts them. Firestore only carries the connection details, including the
devices' IP addresses, and they are deleted when watching ends. A Google STUN server tells each device its public address.
The library is [webrtc-sdk/android](https://github.com/webrtc-sdk/android), because Google no longer publishes its own
builds; it adds roughly 12 MB per processor type.

### Watch from any network

When two networks won't connect directly, video and recordings can go through
[Cloudflare Realtime TURN](https://developers.cloudflare.com/realtime/turn/). It stays encrypted between the devices.

1. In the Cloudflare dashboard, open Realtime, then TURN Server, and create a key.
2. On the device that is on most of the time, usually the camera, open Settings, then Watch from any network.
3. Tap **Enter the key on this device** and paste the key ID and the key secret.

The key is encrypted with Android Keystore and stays on that device. It creates passes that last 24 hours and shares only
those with your other devices through `users/{uid}/relay/pass`. If you enter a key on another device, the first one drops its
key, so only one device has it. It renews them while it is on standby or Farhand is open.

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
- A sent link shows a notification that opens it when tapped, because Android stops apps from opening things in the
  background. Links and messages pass through Firestore; the target clears them once it has handled the command.
- **Pause it while I'm on a call** needs the Phone permission on the phone taking the call. Android wakes the app when
  the call starts, so nothing runs in between. Calls in apps such as WhatsApp are not detected.
- "When this ends" follows what the media app reports, so an advert that replaces the title can end it early.
- Install the same version on every device. Older versions reject commands they don't know.
- Commands are sent in a transaction, so they fail when the controller is offline instead of being queued.
  The target also skips commands older than 60 seconds.
- A device can only be controlled while its ongoing notification is showing.

## Tests

    ./gradlew testDebugUnitTest

`CommandExecutorTest` runs on a device. It changes the volume and rings briefly. `connectedDebugAndroidTest`
uses every connected device, so set `ANDROID_SERIAL` to choose one.
