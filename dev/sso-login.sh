#!/usr/bin/env bash
# Logs in to the dev server the way the mobile app does and prints a session token.
#   ./sso-login.sh alice                      -> token on stdout
#   curl -H "Authorization: Bearer $(./sso-login.sh alice)" http://localhost:8065/api/v4/users/me
# Any username works; unknown ones are created by the mock IdP with role system_user.
set -euo pipefail
user=${1:?usage: $0 <username>}
server=${MM_SERVER:-http://localhost:8065}
jar=$(mktemp)
trap 'rm -f "$jar"' EXIT

next() { curl -fsS -o /dev/null -b "$jar" -c "$jar" -w '%{redirect_url}' "$1"; }

# 1. App opens /oauth/openid/mobile_login (nginx rewrites it to /oauth/gitlab/), which redirects to the IdP.
idp=$(next "$server/oauth/openid/mobile_login?redirect_to=mmauth://callback")
# 2. The user picks an account at the IdP, which redirects back to /signup/gitlab/complete.
complete=$(next "$idp&user=$user")
# 3. For mobile logins, Mattermost answers with an HTML page linking to
#    mmauth://callback?MMAUTHTOKEN=...&MMCSRF=...&srv=... (and a `Token` header).
curl -fsS -b "$jar" -c "$jar" "$complete" | grep -o 'MMAUTHTOKEN=[^&"]*' | head -1 | cut -d= -f2
