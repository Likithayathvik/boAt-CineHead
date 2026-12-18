# CineHead 2.0

CineHead is the Android phone remote for boAt projectors. It finds a projector over Bluetooth Low Energy (BLE), pairs with it, and controls it: the remote keys, volume and mute, sound settings, a mouse and keyboard mode, voice and text commands, and the projector's Wi-Fi setup.

The projector side is **CineAgent**, an app on the projector that advertises over BLE and runs the commands. CineHead 2.0 works with CineAgent 1.4 and later.

From 18 Dec 2026, **2.0 is the main line**. All new work starts from `main`.

## Editions

| Edition | Package | Login | Use |
|---|---|---|---|
| `full` | `com.boat.cinehead` | boAt account (mobile or email OTP) | The app for users |
| `lite` | `com.boat.cinehead.lite` | None | Testing without an account; installs beside the full app |

## What's in the app

- **Projectors:** BLE scan, connect, auto-connect to the last projector, Disconnect (stays disconnected after the app is reopened).
- **Remote:** D-pad, OK, Back, Home, volume, mute, source, mouse mode and keyboard mode, playback keys, voice and text commands.
- **Sound:** equalizer.
- **Settings:** Projector Wi-Fi, Help & Support (FAQs from the server, support email), About, appearance (dark or light), Share this App.
- **Profile:** name, phone, email, profile photo (on the phone), logout, delete account.
- **Update checks:** CineAgent minimum version (Firebase Realtime Database). The phone app update popup (`/appversion/check`) is built but switched off until the server can answer for CineHead.

## Requirements

- Android Studio (recent), JDK 17 to run Gradle (the code targets Java 11)
- Android SDK 36
- A phone with Android 8.0 (API 26) or later and Bluetooth
- A projector running CineAgent 1.4+

## Setup

1. Copy `local.properties.example` to `local.properties` in the project folder.
2. In `local.properties`, set `sdk.dir` to your Android SDK folder.
3. For the `full` edition, set `boat.unifiedAuthBaseUrl` to the boAt Unified App server. Without it the app still builds, and the login screen says login isn't set up.

`local.properties` is never committed.

## Build and install

```bash
# full edition, debug
./gradlew assembleFullDebug
# lite edition, debug
./gradlew assembleLiteDebug

# install on a connected phone
adb install -r app/build/outputs/apk/full/debug/app-full-debug.apk
```

On Windows use `gradlew.bat`.

## Project layout

```
app/src/main/java/com/boat/cinehead/
  MainActivity.kt          navigation, splash, login gate
  AiProjectorRemoteApp.kt  app start (stores, connection manager)
  net/                     projector connection and commands
    ble/                   BLE scanner and transport
    auth/                  boAt account: login, profile, FAQ, app update APIs
    ProjectorConnectionManager.kt  connect, pair (REGISTER/AUTH), heartbeat, reconnect
  router/                  voice and text command routing
  ui/                      Jetpack Compose screens (Figma 2.0 design)
    discovery/ remote/ equalizer/ settings/ profile/ login/ wifi/ help/ main/ common/ theme/
  util/                    logging, key storage
app/src/full/              Firebase config (full edition only)
app/src/lite/              lite edition manifest
```

## Server APIs (boAt Unified App)

All calls go to `boat.unifiedAuthBaseUrl`. The profile, FAQ and update calls send the access token, and renew it once with `/auth/refresh` on a 401.

| Method | API | Used for |
|---|---|---|
| POST | `/auth/otp` | Send OTP to a mobile number |
| POST | `/auth/login/mobile` | Verify the mobile OTP and log in |
| POST | `/auth/email/otp` | Send OTP to an email |
| POST | `/auth/email/verify` | Verify the email OTP and log in |
| POST | `/auth/refresh` | New access token |
| GET | `/users/self` | Load the profile |
| PATCH | `/users/self` | Save name and email |
| DELETE | `/users` | Delete the account |
| GET | `/faq` | FAQs |
| GET | `/appversion/check` | Phone app update check (switched off) |

## CI/CD

GitHub Actions, in `.github/workflows/android.yml`:

| When | What runs |
|---|---|
| Every push and pull request to `main` | Builds the `full` and `lite` debug APKs and keeps them as build artifacts for 14 days |
| A tag like `v2.0.1` | Builds both APKs and publishes a GitHub Release with them attached |

For a full build with login, add a repository secret named `BOAT_UNIFIED_AUTH_BASE_URL` (Settings > Secrets and variables > Actions). Without it, CI still builds and the login screen says login isn't set up.

### Making a release

1. Raise `versionCode` and `versionName` for both editions in `app/build.gradle.kts`.
2. Commit and push to `main`.
3. Tag and push: `git tag v2.0.1 && git push origin v2.0.1`.
4. CI builds the APKs and attaches them to the release.

## Branches

- `main`: CineHead 2.0, the current line. Keep it buildable.
- New work goes on a branch from `main` and comes back through a pull request, so CI builds it first.
