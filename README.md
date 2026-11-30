# TFDroid

Yo chads! this is one of the first stage of TFD project. it will solve society!

## Downloads

- building is torturous for you, just download the released apk.

## Requirements

- android 11 (API 30) or newer, compatmaxxing
- jdk 17
- Android SDK Platform 36, Build Tools 35.0.0 and ADB

based on gg, the Gradle wrapper provides Gradle 8.13 already. Holy Google binary


## Build d-bug (Linux/Mac)

Just do these! Open a terminal in the project root. Set `JAVA_HOME` to the JDK 17 and `ANDROID_HOME` to the Android SDK directory. OR fuck it and, configure the SDK location in `local.properties` using `sdk.dir` if you want!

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


## Install the APK

Copy the APK to the Android device, and then install it! Done! TFD!
