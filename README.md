# KITCTF Chat

A native Android client for KITCTF Mattermost, written in Kotlin with Jetpack Compose and Material 3. Sign in with KITCTF SSO to chat in channels and DMs or catch up on followed threads. Posts support Markdown, reactions, and attachments. Open images and videos in the media viewer or save other attachments through Android's document picker. Search finds messages in your channels and DMs and opens each result at its post or thread reply. Links to posts on the same server (permalinks) open in the app, and Back returns to where you tapped them. Unread channels and followed threads open at the first new message, and any message can be marked unread from its More menu. Type `@` in a message to pick a person to mention. Drafts are stored on the device, and messages update live while the app is in the foreground.

The launcher artwork comes from the [KITCTF Chat Android icon patch](https://github.com/kitctf/kitctf-chat-mobile/blob/824aa490b3e1cda70dee09321e19093a8a66883b/0002-Change-icon.patch).

## Build

Install JDK 17 or 21 and Android SDK Platform 35, then open the project in Android Studio or run:

```sh
./gradlew assembleDebug
```

Set `ANDROID_HOME` to your Android SDK directory, or set `sdk.dir` in an untracked `local.properties` file. The debug APK is written to `app/build/outputs/apk/debug/`.

## Local Mattermost server

`dev/` holds a NixOS VM that runs the same patched Mattermost build as the KITCTF server. It imports the prod Mattermost, nginx and PostgreSQL modules from the infra repo. Secrets, TLS and Keycloak are left out. A small mock IdP takes Keycloak's place and sends the same extra claims (`mattermost_roles`, `mattermost_channels`).

```sh
cd dev
nix run path:.                   # boots the VM in this terminal; quit with Ctrl-A X
adb reverse tcp:8065 tcp:8065    # the emulator/device reaches the server at http://localhost:8065
adb reverse tcp:8090 tcp:8090    # and the mock IdP, for the in-app SSO step
```

- Server: http://localhost:8065. As in prod, the only login is "OpenID" (KITCTF SSO), which goes to the mock IdP at http://localhost:8090.
- IdP users are listed in `dev/idp-users.json`. You can also type any username on the login page. On first login, users are added to team `kitctf` and the channels named in their `channels` list.
- The VM state is stored in `dev/mattermost-dev.qcow2`. Delete it to start over.
- `dev/sso-login.sh alice` runs the mobile SSO flow and prints a session token for `Authorization: Bearer`.
- `dev/vm-ssh.sh [cmd]` gives a root shell in the VM, for example `dev/vm-ssh.sh mmctl user list` or `dev/vm-ssh.sh journalctl -u mattermost`. All forwarded ports (8065, 8090, 2222) listen on 127.0.0.1 only.
- To test against a local infra checkout: `nix run path:. --override-input infra 'git+file:///path/to/infra?dir=nixos'`.

Debug builds may use plain HTTP to `localhost`, `127.0.0.1` and `10.0.2.2`.
The debug app defaults to `http://localhost:8065`. Release builds default to `https://chat.kitctf.de`.
