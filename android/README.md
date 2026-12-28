# Sonora for Android

This standalone Android 11+ prototype uses MediaStore and MediaPlayer. It plays local
music while the app is visible. Search matches titles, artists and albums. Choosing a
result wraps the library once from that song. Shuffle looks ahead up to 64 songs,
preferring matches on both genre and artist, then genre, then artist.

The Rust mobile core, streaming accounts and background playback are still pending.

## Build on Windows

Install a JDK (17 or newer), Android SDK Platform 35 and Build Tools 35.0.0.
Set ANDROID_HOME to the SDK directory and JAVA_HOME to the JDK. From the repository root:

    ./android/build.ps1
    adb install -r android/build/Sonora-Android-debug.apk

The script generates a local debug key on first use. Keep it for future test updates.

## Test the queue

    javac --release 11 -d android/build/tests android/SongQueue.java android/tests/QueueTest.java
    java -ea -cp android/build/tests id.keii.sonora.QueueTest
