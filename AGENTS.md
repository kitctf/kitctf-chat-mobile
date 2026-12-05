# Agent guide

Native Android client (Kotlin, Jetpack Compose) for the KITCTF Mattermost server. Build instructions are in `README.md`.

The default `java` may be too new for Gradle; the failure is just the version string (for example `27.0.1.1`). Build with JDK 17 or 21 and point at the SDK if there is no `local.properties`, for example:

```sh
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ANDROID_HOME=$HOME/Android/Sdk ./gradlew assembleDebug
```

## The server is patched

KITCTF runs Mattermost 11.7.15 with its own patches, from the infra repo (`git@github.com:kitctf/infra`, `nixos/pkgs/mattermost/patches/`, Mattermost module in `nixos/modules/mattermost/`). Develop against the patched behaviour, not stock Mattermost docs:

- **Login is SSO only.** Username and email login are off. When logged out, `GET /api/v4/config/client?format=old` reports `EnableSignUpWithOpenId=true` and `EnableSignUpWithGitLab=false` (patch 0006).
- **"OpenID" is really the GitLab provider.** The app starts SSO at `/oauth/openid/mobile_login?redirect_to=<app scheme>`. nginx rewrites `/oauth/openid/*` to `/oauth/gitlab/*`, and the server handles it as GitLab (patch 0005). The IdP callback is `/signup/gitlab/complete`.
- **The mobile login ends in an HTML page, not a redirect.** It answers `200` with a page that links to `mmauth://callback?MMAUTHTOKEN=…&MMCSRF=…&srv=…`, and also sends the token in a `Token` response header. The app has to catch that URL (or the header) in its web view or custom tab.
- **Roles and channels come from the IdP.** The `mattermost_roles` and `mattermost_channels` claims (`team:channel`) set roles and join channels on each login (patches 0007, 0009).
- **Prod has a license signed with KITCTF's own key** (patch 0010). The dev VM can't reproduce it and runs unlicensed. Don't rely on licensed-only behaviour without checking prod.
- Patch 0008, patch 0011 (a portal link in the webapp) and all webapp patches don’t matter for this app.

When the infra patches change, re-check this list.

## Dev server: `dev/`

A NixOS VM that runs prod's exact Mattermost build, imports prod's NixOS modules, and swaps Keycloak for a mock IdP (`dev/mock-idp.py`, users in `dev/idp-users.json`).

Run it without a terminal attached, and stop it over SSH:

```sh
cd dev
nix build path:. -o result                                   # first build compiles Mattermost (not in any cache)
./result/bin/run-mattermost-dev-vm < /dev/null > /dev/null &   # or as a background task
until curl -fsS http://localhost:8065/api/v4/system/ping; do sleep 2; done
./vm-ssh.sh poweroff                                         # when done
```

- **API as a user:** `curl -H "Authorization: Bearer $(dev/sso-login.sh alice)" http://localhost:8065/api/v4/users/me`. Any username works.
- **Inside the VM:** `dev/vm-ssh.sh <cmd>` runs as root. Useful commands: `journalctl -u mattermost`, `mmctl …` (local mode, no login), `systemctl status mattermost-seed mock-idp`.
- **Emulator access:** run `adb reverse tcp:8065 tcp:8065`, `adb reverse tcp:8090 tcp:8090` and `adb reverse tcp:8091 tcp:8091`. The app then uses `http://localhost:8065`, the login browser reaches the IdP at `localhost:8090`, and the mock Giphy's GIFs load from `localhost:8091`. Debug builds allow cleartext HTTP to `localhost`, `127.0.0.1` and `10.0.2.2` (`app/src/debug/`).
- **Seed data:** team `kitctf` with channels `town-square`, `off-topic`, `pwn`, `web`, `crypto`, and private `secret`.
- **Plugins:** prod's Giphy plugin runs against a mock Giphy API (`dev/mock-giphy.py`, reached through a hosts entry and a CA the VM trusts), so `/gif` and its Send/Shuffle/Cancel buttons work. The real API key lives in prod's System Console, not in infra. Prod's Calls plugin needs Mattermost 12 and doesn't start.

### Pitfalls

- **Use `path:` flake refs** (`nix build path:.`) while files under `dev/` are uncommitted. Plain `.` ignores untracked files.
- **Take the package from prod's config.** The patched package comes from `infra.nixosConfigurations.nix-02.config.services.mattermost.package`. `nixosConfigurations.nix-02.pkgs.mattermost` is **stock** Mattermost, because prod applies its overlay through `specialArgs`. To check, compare against prod's store path with `nix eval --raw path:.#mattermost.outPath`.
- **Use a local infra checkout** with `--override-input infra 'git+file:///path/to/infra?dir=nixos'`. Otherwise the flake uses the locked GitHub revision.
- **Delete `dev/mattermost-dev.qcow2` after changing users, passwords or seed data.** State persists across rebuilds, and NixOS does not reset the passwords of users that already exist.
- **`admin` is a reserved username.** Mattermost replaces it with a random string, so the admin test user is `ada`.
- **Don't use `pgrep -f`/`pkill -f` with a pattern that also appears in your own command line**, or they match their own shell. Stop the VM with `dev/vm-ssh.sh poweroff`.
- **The `mattermost_config` database** needs an ownership fix on fresh PostgreSQL 16, which `vm.nix` handles. If Mattermost fails with `permission denied for schema public`, that's the cause.
