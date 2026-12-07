# Keep names as they are, so that a crash report can be read without a mapping file.
-dontobfuscate

# WebRTC's native library finds its Java classes and methods by name.
-keep class org.webrtc.** { *; }
