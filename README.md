# TFDroid

Yo chads! this is one of the first stage of TFD project. it will solve society!

## Downloads

- building is torturous for you, just download the released apk.

- **[Download latest released TFDroid universal APK unlimited money no virus here chads!](https://github.com/duyanhHSGS/TFDroid/releases/download/v0.1.2-dev/TFDroid-v0.1.2-dev-universal.apk)**

- Version of the apk above is v0.1.2-dev

## Requirements

- android 11 (API 30) or newer, compatmaxxing
- jdk 17
- Android SDK Platform 36, Build Tools 35.0.0 and ADB
- Rust 1.88+, rustup, ndk, unzip

based on gg, the Gradle wrapper provides Gradle 8.13 already. Holy Google binary

## Build (Linux)

Pov, you are end user and cloned this, just do these! Open a terminal in the project root. run the script:
```bash
"$PWD/build_universal_apk.sh"
```

the universal APK with grox for all four chips will be hopefully in `dist/TFDroid-universal.apk`. It is already signed! just copy it to your phone and install it!


below is the torturous route, try it if you want!


## Build d-bug (Linux/Mac)

Set `JAVA_HOME` to the JDK 17 and `ANDROID_HOME` to the Android SDK directory. OR fuck it and, configure the SDK location in `local.properties` using `sdk.dir` if you want!

Example on Ubuntu: 
```bash
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64
export ANDROID_HOME=~/Android/Sdk
```

Then run this:

```bash
"$PWD/gradlew" -p "$PWD" assembleDebug
```

APK output should be in: `app/build/outputs/apk/debug/app-debug.apk`

## Build d-bug with grox
To use native grox (i refer it as, standing for ngrok), for some fucking reason that is too bullshit that i dont want to describe, you currently must rebuild it instead of using from the maven gods. 

this hullo method works on arm64, arm32, x86 and x86_64 chips, holy compat

you will like to use Rust 1.88+ and set `ANDROID_NDK_HOME` to Android NDK directory.

Install the Rust targets:

```bash
rustup target add aarch64-linux-android armv7-linux-androideabi i686-linux-android x86_64-linux-android
```

Build the dogshit, before the main app:

```bash
bash "$PWD/native/grox/build-android.sh" && "$PWD/gradlew" -p "$PWD" assembleDebug
```


## Install the APK

- Copy the released APK to the Android device, and then install it! Done! TFD!

- the debug apk you just built can or must be installed using adb, since it was marked as test only! google angry!

```bash
adb install -r -t "$PWD/app/build/outputs/apk/debug/app-debug.apk"
```