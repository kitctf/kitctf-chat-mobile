"""Tiny OAuth2 IdP that stands in for Keycloak in the dev VM.

Mattermost's (patched) GitLab provider sends the browser to /authorize, swaps the code at
/token and reads the user from /userinfo. Prod Keycloak adds the KITCTF-specific claims
`mattermost_roles` and `mattermost_channels` (see infra patches 0007 and 0009); this mock does too.

No security at all: the code *is* the user key and the access token is derived from it.
"""

import html
import json
import os
import sys
import zlib
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlencode, urlparse

USERS = json.load(open(sys.argv[1]))
PORT = int(os.environ.get("PORT", "8090"))


def user_info(key):
    u = USERS[key]
    return {
        # Keycloak's mattermost-id-gen mapper derives a stable numeric id; mimic that.
        "id": u.get("id", zlib.crc32(key.encode()) or 1),
        "username": u.get("username", key),
        "preferred_username": u.get("username", key),
        "email": u.get("email", f"{key}@example.com"),
        "name": u.get("name", key),
        "mattermost_roles": u.get("roles", ["system_user"]),
        "mattermost_channels": u.get("channels", []),
    }


class Handler(BaseHTTPRequestHandler):
    def _send(self, status, body, content_type="application/json", headers=None):
        data = body.encode() if isinstance(body, str) else body
        self.send_response(status)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(data)))
        for k, v in (headers or {}).items():
            self.send_header(k, v)
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self):
        url = urlparse(self.path)
        q = {k: v[0] for k, v in parse_qs(url.query).items()}

        if url.path == "/authorize":
            if "user" in q:
                if q["user"] not in USERS:  # ad-hoc user typed into the form
                    USERS[q["user"]] = {}
                sep = "&" if "?" in q["redirect_uri"] else "?"
                target = q["redirect_uri"] + sep + urlencode({"code": q["user"], "state": q.get("state", "")})
                return self._send(302, "", headers={"Location": target})
            hidden = "".join(
                f'<input type="hidden" name="{html.escape(k)}" value="{html.escape(v)}">' for k, v in q.items()
            )
            buttons = "".join(
                f'<button name="user" value="{html.escape(k)}">{html.escape(k)}'
                f' <small>{html.escape(" ".join(u.get("roles", ["system_user"])))}</small></button>'
                for k, u in USERS.items()
            )
            page = f"""<!doctype html><meta name=viewport content="width=device-width">
<title>Mock KITCTF SSO</title>
<style>body{{font-family:sans-serif;max-width:28em;margin:2em auto;padding:0 1em}}
button{{display:block;width:100%;padding:.8em;margin:.4em 0;font-size:1.1em}}</style>
<h1>Mock KITCTF SSO</h1><p>Log in as:</p>
<form action="/authorize">{hidden}{buttons}</form>
<form action="/authorize">{hidden}<p>or any username (gets <code>system_user</code>):</p>
<input name="user" required style="font-size:1.1em;width:100%"><button>Log in</button></form>"""
            return self._send(200, page, "text/html; charset=utf-8")

        if url.path == "/userinfo":
            token = self.headers.get("Authorization", "").removeprefix("Bearer ").strip()
            key = token.removeprefix("mock-")
            if key not in USERS:
                return self._send(401, '{"error":"invalid_token"}')
            return self._send(200, json.dumps(user_info(key)))

        self._send(404, '{"error":"not_found"}')

    def do_POST(self):
        if urlparse(self.path).path != "/token":
            return self._send(404, '{"error":"not_found"}')
        length = int(self.headers.get("Content-Length", 0))
        form = {k: v[0] for k, v in parse_qs(self.rfile.read(length).decode()).items()}
        code = form.get("code", "")
        if code not in USERS:
            return self._send(400, '{"error":"invalid_grant"}')
        self._send(200, json.dumps({"access_token": f"mock-{code}", "token_type": "bearer", "expires_in": 3600}))


ThreadingHTTPServer(("0.0.0.0", PORT), Handler).serve_forever()
