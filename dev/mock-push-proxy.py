#!/usr/bin/env python3
"""A stand-in for Mattermost's push proxy, to try notifications in the debug app without Firebase.

The server sends each push notification here, as it would to the real proxy. Instead of handing it to Firebase this
passes it to the debug app on a running emulator or device with `adb`, as the proxy would deliver it: the server's
fields as Firebase data, with `is_id_loaded` as `id_loaded`. The app's `DebugPushReceiver` takes it from there.

Setup (the VM reaches this machine at 10.0.2.2; the app's token is whatever you choose):

    dev/vm-ssh.sh mmctl config set EmailSettings.SendPushNotifications true
    dev/vm-ssh.sh mmctl config set EmailSettings.PushNotificationServer http://10.0.2.2:8092
    adb shell am broadcast -a com.example.mattermost.DEBUG_TOKEN -n de.kitctf.chat.debug/com.example.mattermost.DebugPushReceiver --es token test-token
    dev/mock-push-proxy.py            # then message the signed-in user from another account

Only notifications for a token that was registered this way are delivered. Set ANDROID_SERIAL to pick the device.
"""

import json
import os
import shlex
import subprocess
import sys
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

PORT = int(os.environ.get("PORT", "8092"))
SERIAL = os.environ.get("ANDROID_SERIAL", "emulator-5554")
ADB = os.environ.get("ADB", "adb")


def firebase_data(push):
    data = {}
    for key, value in push.items():
        if key in ("device_id", "platform") or value in (None, ""):
            continue
        if key == "is_id_loaded":
            data["id_loaded"] = "true" if value else "false"
        elif isinstance(value, bool):
            data[key] = "true" if value else "false"
        else:
            data[key] = str(value)
    return data


def deliver(data):
    text = json.dumps(data)
    command = (
        "am broadcast -a com.example.mattermost.DEBUG_PUSH -n de.kitctf.chat.debug/com.example.mattermost.DebugPushReceiver --es data "
        + shlex.quote(text)
    )
    result = subprocess.run([ADB, "-s", SERIAL, "shell", command], capture_output=True, text=True)
    print("  ->", result.stdout.strip().splitlines()[-1:] or result.stderr.strip(), flush=True)


class Handler(BaseHTTPRequestHandler):
    def do_POST(self):
        body = self.rfile.read(int(self.headers.get("Content-Length", "0")))
        print(self.command, self.path, body.decode(errors="replace"), flush=True)
        if self.path.endswith("/send_push"):
            push = json.loads(body)
            # Answer the server first, like the real proxy; the app asks the server about the push right away.
            threading.Thread(target=deliver, args=(firebase_data(push),)).start()
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", "15")
        self.end_headers()
        self.wfile.write(b'{"status":"OK"}')

    def log_message(self, *args):
        pass


if __name__ == "__main__":
    print(f"Mock push proxy on :{PORT}, delivering to {SERIAL}", file=sys.stderr, flush=True)
    ThreadingHTTPServer(("0.0.0.0", PORT), Handler).serve_forever()
