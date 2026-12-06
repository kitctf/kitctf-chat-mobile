#!/usr/bin/env python3
"""A stand-in for the Giphy API, so that prod's Giphy plugin works in the dev VM.

Answers the plugin's `random` and `search` calls on HTTPS (the VM maps api.giphy.com to this machine and trusts
the certificate's CA), and serves the GIFs it hands out over plain HTTP: small animations of a square moving across
a background whose colour depends on the GIF's number, so that shuffling visibly changes the picture.

Usage: mock-giphy.py <cert.pem> <key.pem>; ports from API_PORT (443) and GIF_PORT (8091).
"""

import json
import os
import random
import re
import ssl
import struct
import sys
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse

API_PORT = int(os.environ.get("API_PORT", "443"))
GIF_PORT = int(os.environ.get("GIF_PORT", "8091"))
GIF_COUNT = 20
RENDITIONS = ["fixed_height_small", "fixed_height", "fixed_width", "fixed_width_small", "downsized", "original"]


def gif_url(number):
    return f"http://localhost:{GIF_PORT}/gifs/{number}.gif"


def gif_data(number):
    return {"id": str(number), "images": {name: {"url": gif_url(number)} for name in RENDITIONS}}


def make_gif(number, width=160, height=100, frames=6):
    """An animated GIF without compression: 7-bit LZW codes with a clear code before the table would grow."""
    hue = number * 47 % 360
    background = hsv(hue, 0.35, 0.95)
    square = hsv((hue + 180) % 360, 0.8, 0.6)
    palette = [background, square] + [(0, 0, 0)] * 126
    out = bytearray(b"GIF89a")
    out += struct.pack("<HHBBB", width, height, 0xF6, 0, 0)  # global table of 128 colours
    for colour in palette:
        out += bytes(colour)
    out += b"\x21\xff\x0bNETSCAPE2.0\x03\x01\x00\x00\x00"  # loop forever
    size = height // 2
    for frame in range(frames):
        x0 = (width - size) * frame // (frames - 1)
        pixels = [1 if x0 <= x < x0 + size and height // 4 <= y < height // 4 + size else 0
                  for y in range(height) for x in range(width)]
        out += b"\x21\xf9\x04\x00" + struct.pack("<H", 12) + b"\x00\x00"  # 120 ms per frame
        out += b"\x2c" + struct.pack("<HHHHB", 0, 0, width, height, 0)
        out += b"\x07" + sub_blocks(lzw_uncompressed(pixels))
    out += b"\x3b"
    return bytes(out)


def lzw_uncompressed(pixels, min_size=7):
    clear, end = 1 << min_size, (1 << min_size) + 1
    codes = []
    for start in range(0, len(pixels), (1 << min_size) - 2):
        codes.append(clear)
        codes.extend(pixels[start:start + (1 << min_size) - 2])
    codes.append(end)
    bits, count, data = 0, 0, bytearray()
    for code in codes:
        bits |= code << count
        count += min_size + 1
        while count >= 8:
            data.append(bits & 0xFF)
            bits >>= 8
            count -= 8
    if count:
        data.append(bits & 0xFF)
    return bytes(data)


def sub_blocks(data):
    return b"".join(bytes([len(data[i:i + 255])]) + data[i:i + 255] for i in range(0, len(data), 255)) + b"\x00"


def hsv(h, s, v):
    c = v * s
    x = c * (1 - abs((h / 60) % 2 - 1))
    r, g, b = [(c, x, 0), (x, c, 0), (0, c, x), (0, x, c), (x, 0, c), (c, 0, x)][int(h // 60) % 6]
    return tuple(round((channel + v - c) * 255) for channel in (r, g, b))


class Api(BaseHTTPRequestHandler):
    def do_GET(self):
        url = urlparse(self.path)
        query = parse_qs(url.query)
        if not query.get("api_key", [""])[0]:
            return self.send_json(401, {"message": "No API key found in request."})
        if url.path == "/v1/gifs/random":
            return self.send_json(200, {"data": gif_data(random.randrange(GIF_COUNT))})
        if url.path == "/v1/gifs/search":
            offset = int(query.get("offset", ["0"])[0] or 0)
            page = [gif_data(n % GIF_COUNT) for n in range(offset, offset + 5)]
            return self.send_json(200, {"data": page, "pagination": {"offset": offset + 5}})
        self.send_json(404, {"message": "Not found"})

    def send_json(self, status, body):
        data = json.dumps(body).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)


class Gifs(BaseHTTPRequestHandler):
    def do_GET(self):
        match = re.fullmatch(r"/gifs/(\d+)\.gif", urlparse(self.path).path)
        if not match:
            self.send_error(404)
            return
        data = make_gif(int(match.group(1)))
        self.send_response(200)
        self.send_header("Content-Type", "image/gif")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)


def main():
    cert, key = sys.argv[1], sys.argv[2]
    api = ThreadingHTTPServer(("0.0.0.0", API_PORT), Api)
    context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    context.load_cert_chain(cert, key)
    api.socket = context.wrap_socket(api.socket, server_side=True)
    threading.Thread(target=api.serve_forever, daemon=True).start()
    ThreadingHTTPServer(("0.0.0.0", GIF_PORT), Gifs).serve_forever()


if __name__ == "__main__":
    main()
