# Stylise

Design watch faces for Galaxy Watch on your phone, with tiles to match, and put them on your watch without a laptop.

**[Try it in your browser](https://codeprius.github.io/stylise/)**. The demo is the real editor; only sending to a watch needs the app.

![Six faces, each with its activity, heart rate, weather and apps tile](docs/faces-and-tiles.webp)

- Pick a picture: it sets the colours, the lettering and the layout of six faces. There are twelve looks, and eleven more faces that need no picture.
- Tap any part of the face to move it, resize it or change it. See it awake, always-on, and as tiles.
- **Put on watch** builds and signs a real watch face on the phone and installs it over Bluetooth.
- Up to eight faces live on the watch at once. Long-press there to switch between them.

![The editor and the home screen](docs/app.webp)

Needs a watch on **Wear OS 6** (One UI 8 Watch) and an Android 10+ phone.

## Install (once)

1. Install Android Studio and open it once so it sets up the Android SDK.
2. Phone: turn on USB debugging in Developer options and plug it in.
3. Watch: turn on Wireless debugging, then `adb pair` and `adb connect` it.
4. In this folder: `powershell -ExecutionPolicy Bypass -File app\install.ps1`

After that the laptop isn't needed again. Friends only need the phone APK from `app/phone/build/outputs/apk/debug`:
it carries the watch app inside and installs it over Wi-Fi with the button on its first screen. Android asks each
watch to approve the phone once, with the six-digit code under Wireless debugging > Pair new device.

You can also build on any system with `cd app && ./gradlew :phone:assembleDebug` (Java 17 or newer and the Android SDK). The first build makes signing keys of your own (`app/keys.gradle.kts`). They are not in git: keep a copy, because updates need the same keys.

## Tiles

Four tiles take on the look of the face that is on the watch: **Activity**, **Heart rate**, **Weather** and **Apps**. To add them, swipe past the last tile on the watch, tap Add tiles and choose the ones from Stylise. Steps, heart rate and your rough location are asked for in the Stylise app on the watch.

- Everything about their looks is made on the phone by `web/tiles.js`: a background, a sheet of 30 icons in one of twelve drawing styles, and a list of what to draw where. The watch (`Painter.kt`) fills in the numbers.
- Steps and heart rate come from the watch's own Health Services and never leave it. Numbers can differ a little from Samsung Health.
- Weather comes from [Open-Meteo](https://open-meteo.com) (CC BY 4.0, free for non-commercial use), which gets your place rounded to about 10 km.
- Stress can't be read: Samsung doesn't share it with other apps. The Apps tile has a shortcut to it instead.

**What an app cannot change:** the tiles of other apps, the icons on the watch's app screen, and the system's own menus. Each face does declare its colours in the standard way (`ColorConfiguration`), for watches that colour their menus after the face. Whether a watch does that is up to its maker.

## Putting a face on the watch

**Put on watch** sends the chosen face alone, so it is there in seconds; the other saved faces follow in one file afterwards. The files carry only the fonts and pictures they use (`web/apk.js`). What was sent is written down first and confirmed by the watch, so the home screen matches the watch even if the app was closed meanwhile. A face picked on the watch itself, under Customise, is something Wear OS doesn't tell the phone: tap the line under the watch to say which one it is.

## Saving

A face is kept when you tap Save, or when it reaches the watch. Leaving the editor with anything else asks first. If the phone closes the app in the middle of an edit, the next start offers what was left.

## Live updates

While you edit the face that is on the watch, each change is sent by itself about a second after you stop. Wear OS can only replace a whole face, so every update is a small new watch face. Only the edited face travels then; the full set returns when you leave the editor. The green switch under the preview turns it off.

## Accounts (optional)

Faces are saved on the phone first. With an account they are also saved to your own Firebase project, so they come back after a reinstall.

1. https://console.firebase.google.com > create a project (the free Spark plan is enough).
2. Authentication > Get started > Sign-in method > Email/Password > Enable.
3. Firestore > Create database > Standard edition, a location near you, production mode.
4. Firestore > Rules: replace everything with `cloud/firestore.rules` and Publish. Without this nobody can save.
5. Project settings > General: copy the Project ID and the Web API key into `web/cloud-config.js`, then build.

For **Continue with Google** (phones with Android 14 or later):

1. Authentication > Sign-in method > Google > Enable.
2. Project settings > Your apps > Add app > Android: package `com.tree.slipring.studio`, and the SHA-1 of the key the app is signed with (`keytool -list -v -keystore app/studio.keystore -storepass android`). A copy from Google Play is signed with Play's own key: add that SHA-1 too.
3. Optional: put the Web client ID from the Google sign-in method in `web/cloud-config.js` as `google`. Left empty, the app asks Firebase for it.

Stored per person under `users/<uid>`: `faces` (each design) and `pics` (pictures, in pieces under 1 MB). Deleting the account in the app deletes all of it.

## What's where

- `web/engine.js`  picture to theme, the six faces, every part, watch face output, live preview
- `web/extras.js`  the six newer styles (Deco, Blueprint, Pocket, Night Drive, Ink Wash, Cathedral), with their effects and edges
- `web/tiles.js`   the matching tiles: colours, icons, layouts and their previews
- `web/ui.js`      the editor, faders, Reset, and the app theme taken from the picture
- `web/intro.js`   the ticking watch that opens the app
- `web/welcome.js` the red and gold first screen that puts the watch app on the watch
- `web/cases.js`   watch models and how their bodies are drawn (add new ones to `WATCHES`, and their model codes to `CODES` so they are picked automatically)
- `web/cloud.js`   accounts, and the exchange of faces with the database
- `web/account.js` the account screen
- `web/apk.js`     packs and signs the watch face on the phone
- `app/phone`      Android app around `web/`; checks the face with Google's validator and sends it
- `app/phone/.../WatchSetup.kt`, `AdbLink.kt`, `Spake.kt`  find the watch, pair with its code and install the watch app
- `app/phone/.../GoogleLine.kt`  opens Android's own Google account sheet
- `app/phone/.../Delivery.kt`  carries on sending when the screen is closed, and notes how far it got
- `app/phone/.../Cloud.kt`  the page's only line to the internet (three Google addresses), and the locked-away sign-in
- `app/wear`       watch app; receives and installs through Watch Face Push
- `app/wear/.../Tiles.kt`, `Painter.kt`, `Look.kt`  the tiles; `Vitals.kt` steps and heart rate, `Sky.kt` weather, `OpenActivity.kt` shortcuts
- `template/`      blank watch face that gets filled in (`tools/make_template.sh` rebuilds it)

The watch file holds up to 8 faces (`MOST` in `engine.js`). `compileSet` turns them, and the colour, background, second hand and readings choices, into the options of the watch's own long-press > Customise screen.

To add a part: give it an entry in `PARTS` (its controls), `NEW` (its defaults) and `emit` (how it is drawn), all in `engine.js`.
To add a face: add it to `FACES` and `buildFace`.

## Checks

Every push builds both apps and draws the tiles with Android's own graphics (`.github/workflows/build.yml`); the apps and the pictures are under that run's artifacts. Run the same with `./gradlew :wear:testDebugUnitTest`.

## Licence

The code is under the [MIT licence](LICENSE). The fonts are under the SIL Open Font License, see `web/fonts/CREDITS.txt`; Bouncy Castle's licence is in `web/LICENCES.txt`. The install flow follows Google's Watch Face Push and Androidify samples.

Stylise is not connected with Samsung or Google. Galaxy Watch and Samsung Health are trademarks of Samsung; Wear OS is a trademark of Google.
