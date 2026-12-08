# KITCTF Chat

A native Android client for KITCTF Mattermost, written in Kotlin with Jetpack Compose and Material 3. Sign in with KITCTF SSO to chat in channels and DMs or catch up on followed threads.

- **Messages:** Markdown, every Mattermost emoji and the server's custom emojis, reactions from a searchable picker that shares Mattermost's recent emojis (long-press one to see who reacted), and attachments, picked from your recent photos, the camera, the gallery or your files. Long-press a message to react, reply in a thread, copy or select its text, or edit it. Several pictures in one message are tiled in a grid; tap one to open the media viewer, or save other attachments through Android's document picker. Mentions are highlighted, and mentions of you stand out.
- **Writing:** type `@` to mention someone and `:` to pick an emoji. Messages that start with `/` run as slash commands, and replies only you can see appear in the conversation until you dismiss them. Drafts are stored on the device.
- **Finding things:** search finds messages in your channels and DMs and opens each result at its post or thread reply. The @ button on the Threads screen lists Recent mentions. The pencil button starts a direct message or browses public channels to join.
- **Channels:** tap a channel's name for its purpose, header, pinned messages and members. Long-press a message to pin it, mark it unread or copy its link. The list follows your sidebar categories from the web app, with channels and DMs in separate tabs; tap a category to collapse it. Long-press a conversation to add it to your favourites, move it to another category or a new one, mute it, or leave it; a closed DM comes back when a new message arrives.
- **You:** your picture and name at the top of the channel list open your status (online, away, offline or Do not disturb for a while), a custom status with an emoji, your nickname and position, what notifies you, the app's settings and signing out. With several teams, you switch between them there too. A channel's info has its own notification settings, such as mute and whether `@channel` counts. All of it is kept on the server, so it applies to your other devices too.
- **Links and sharing:** links to messages, channels and DMs on the server open in the app, and Back returns to where you tapped them. On Android 12 and later, allow `chat.kitctf.de` links under your picture > Settings > Open chat links in this app. Share text and files from other apps to send them to a conversation.
- **Notifications:** push notifications arrive through Firebase Cloud Messaging, like in the other Mattermost apps: the app registers its token on its session, the server hands each notification to its push proxy, and the proxy sends it to the device. Notifications are grouped by channel (or followed thread), show the avatar, and can be answered or marked read from the shade; they go away when the conversation is read here or elsewhere. While the app is open, it makes them itself from its live connection, by the same notification settings, except for messages in the conversation on screen. See [Push notifications](#push-notifications).
- **Calls:** voice calls through the server's Calls plugin. A phone button in a conversation's top bar starts a call (a channel asks first; a direct message just calls), and a strip under the bar, a card in the messages and a phone mark in the channel list show a running call and join it. The call screen lists who is in it, who is talking, who is muted and who has a hand up, with buttons to mute, choose speaker, headset or Bluetooth, raise your hand and leave (the host can also end it for everyone). Close it to chat on while a bar at the top keeps the call one tap away; an ongoing notification with Mute and Hang Up keeps it going in the background. You can join without the microphone and just listen. Video and watching a screen share aren't supported. See [Calls](#calls).
- Unread channels and followed threads open at the first new message. Messages update live while the app is in the foreground, and the open conversation comes back after Android stops the app.

The launcher artwork comes from the [KITCTF Chat Android icon patch](https://github.com/kitctf/kitctf-chat-mobile/blob/824aa490b3e1cda70dee09321e19093a8a66883b/0002-Change-icon.patch).
The icons in `app/src/main/res/drawable/ic_*.xml` are [Material Symbols](https://github.com/google/material-design-icons) by Google, under the Apache License 2.0.

## Build

Install JDK 17 or 21 and Android SDK Platform 35, then open the project in Android Studio or run:

```sh
./gradlew assembleDebug
```

Set `ANDROID_HOME` to your Android SDK directory, or set `sdk.dir` in an untracked `local.properties` file. The debug APK is written to `app/build/outputs/apk/debug/`. It is a separate app, `de.kitctf.chat.debug` ("KITCTF Chat (debug)"), so it installs next to the real one and signs in on its own.

`./gradlew assembleDev` builds the dev version: a release build (`app/build/outputs/apk/dev/`) that is another app too, `de.kitctf.chat.dev` ("KITCTF Chat (dev)"), and talks to `https://chat.kitctf.de`. It is signed with its own key, never the release key: set the Gradle properties `dev.keystore` (a path), `dev.storePassword`, `dev.keyAlias` and optionally `dev.keyPassword`, or leave them out to use Android's debug key. The `dev.yml` workflow builds it for every push to `master` and `workflow_dispatch`, and uses the `DEV_KEYSTORE` (base64) and `DEV_PASSWORD` secrets with alias `kitctf_chat_dev` when they exist. A new key: `keytool -genkeypair -keystore dev.keystore -alias kitctf_chat_dev -keyalg RSA -keysize 4096 -validity 36500`, then `base64 -w0 dev.keystore | gh secret set DEV_KEYSTORE`.

## Automated tests

Run the JVM tests with `./gradlew testDebugUnitTest`. With an Android emulator running, run the workspace UI tests with:

```sh
./gradlew :app:connectedUiTestAndroidTest -Pandroid.testInstrumentationRunnerArguments.size=medium
```

These tests install `de.kitctf.chat.uitest` alongside the normal app. Each workspace test starts its own local HTTP fixture with a seeded channel list and timeline. The send and reorder tests check both the visible result and the request the app sent. Use Compose semantics to find controls and `performTouchInput` for gestures such as long presses and drags.

For the patched SSO test, start the [local Mattermost server](#local-mattermost-server) and reverse ports `8065` and `8090` to the emulator. Then run:

```sh
./gradlew :app:connectedUiTestAndroidTest -Pandroid.testInstrumentationRunnerArguments.size=large
```

The SSO test chooses `alice` in the mock IdP and verifies that the app opens her workspace after the HTML callback. Omit the `size` argument to run both suites when the VM is available. The HTML report is at `app/build/reports/androidTests/connected/uiTest/index.html`.

Pass `-PgrantUiTestPermissions` when running the notification actions test on Android 13 or later. This grants runtime permissions when Gradle installs the isolated test APK. The test invokes the reply and mark-read actions from posted Android notifications using a local fixture.

For the two-way Calls test, run `dev/calls-bot.sh ada -channel kitctf/pwn -send speech` in a separate terminal while the VM is up. Keep ports `8065` and `8090` reversed as for SSO. The emulator reaches the VM's WebRTC endpoint over UDP port `8443` through its host loopback address. Run:

```sh
./gradlew :app:connectedUiTestAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.size=large \
  -Pandroid.testInstrumentationRunnerArguments.callsBot=true \
  -PgrantUiTestPermissions
```

The test joins Ada's call, verifies sent and received audio packets through WebRTC stats, raises and lowers a hand, returns to chat and hangs up there.

To exercise the Giphy plugin against the VM's mock service, also reverse port `8091` and pass `-Pandroid.testInstrumentationRunnerArguments.giphyMock=true` when running the large tests. The test verifies that Cancel leaves the channel unchanged and Send publishes the GIF.

See [Android feature coverage](TEST_COVERAGE.md) for the behaviors under test and the remaining regression cases.

## Push notifications

The app receives notifications through Firebase Cloud Messaging. Like the KITCTF build of the official app, it uses Mattermost's own Firebase project (the public values from the official app's `google-services.json`, set in `app/build.gradle.kts`), so the Mattermost push proxy that the server is configured with, which sends with that project's credentials, can reach it. The server needs nothing else for this app. Mattermost has rotated that key before; if a fresh install gets no token (`API key expired` in the log), copy the current key from the official repository.

To use your own Firebase project, register an Android app with the package `de.kitctf.chat` (and `de.kitctf.chat.dev` for the dev build) and set `firebase.apiKey`, `firebase.appId`, `firebase.projectId` and `firebase.senderId` (from its `google-services.json`) as Gradle properties, for example in `~/.gradle/gradle.properties`. Your own push proxy must then send with that project's service account.

Android 13 and later ask for the notification permission once after sign-in, and never again if it was denied: use "Android notification settings" in Settings to allow it. The app registers its token on every start and says nothing when that fails. If notifications don't arrive, "Re-register notifications" in Settings starts over with a new token and shows what went wrong, such as no token from Google, a refused registration or Android blocking the app. The same errors go to the log under the tag `Push`.

To try notifications against the dev VM, `dev/mock-push-proxy.py` plays the push proxy and passes what the server sends to a debug build with `adb`; its header explains the setup. The server holds back a push for the channel the user has just been looking at.

## Calls

Calls follow the Mattermost apps' protocol for the plugin's own media server (`rtcd`): the app joins over a websocket of its own, offers the first WebRTC connection with a `calls-dc` data channel, answers the server's offers, and takes a lock on that data channel before it offers a change, such as the first time the microphone is turned on. Audio goes through the `stream-webrtc-android` build of libwebrtc. The call lives in the `Calls` object and `CallSession`, not in a screen, and `CallService` is the foreground service that lets it go on in the background. The plugin is read from `/plugins/com.mattermost.calls/` (running calls and settings) and the same websocket as chat messages, so calls need nothing from the server beyond the plugin. Ringing for direct messages follows the plugin's "Enable ringing" setting. Pushes for calls aren't handled yet, so an incoming call only shows while the app is connected.

To try a call against the dev VM, start one in `~pwn` and join with `dev/calls-bot.sh alice -channel kitctf/pwn`; its log shows the app's audio arriving. See `AGENTS.md` for the emulator setup.

## Local Mattermost server

`dev/` holds a NixOS VM that runs the same patched Mattermost build as the KITCTF server. It imports the prod Mattermost, nginx and PostgreSQL modules from the infra repo. Secrets, TLS and Keycloak are left out. A small mock IdP takes Keycloak's place and sends the same extra claims (`mattermost_roles`, `mattermost_channels`).

```sh
cd dev
nix run path:.                   # boots the VM in this terminal; quit with Ctrl-A X
adb reverse tcp:8065 tcp:8065    # the emulator/device reaches the server at http://localhost:8065
adb reverse tcp:8090 tcp:8090    # and the mock IdP, for the in-app SSO step
adb reverse tcp:8091 tcp:8091    # and the mock Giphy's GIFs
```

- Server: http://localhost:8065. As in prod, the only login is "OpenID" (KITCTF SSO), which goes to the mock IdP at http://localhost:8090.
- IdP users are listed in `dev/idp-users.json`. You can also type any username on the login page. On first login, users are added to team `kitctf` and the channels named in their `channels` list.
- The VM state is stored in `dev/mattermost-dev.qcow2`. Delete it to start over.
- `dev/sso-login.sh alice` runs the mobile SSO flow and prints a session token for `Authorization: Bearer`.
- The VM also runs Calls and Giphy. The mock Giphy API (`dev/mock-giphy.py`) hands out generated GIFs from http://localhost:8091. See `AGENTS.md` for the tested Calls version and media routing.
- `dev/vm-ssh.sh [cmd]` gives a root shell in the VM, for example `dev/vm-ssh.sh mmctl user list` or `dev/vm-ssh.sh journalctl -u mattermost`. All forwarded ports (8065, 8090, 8091, 2222) listen on 127.0.0.1 only.
- To test against a local infra checkout: `nix run path:. --override-input infra 'git+file:///path/to/infra?dir=nixos'`.

Debug builds may use plain HTTP to `localhost`, `127.0.0.1` and `10.0.2.2`.
The debug app defaults to `http://localhost:8065`. Release builds default to `https://chat.kitctf.de`.
