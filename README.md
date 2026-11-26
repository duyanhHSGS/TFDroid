# TFDroid

Yo chads!

## Requirements

- Android 11 (API 30) or newer
- JDK 17
- Android SDK Platform 36, Build Tools 35.0.0 and Platform Tools (ADB)

The Gradle wrapper provides Gradle 8.13 already.


## Build (Linux/Mac)

Open a terminal in the project root. Set `JAVA_HOME` to the JDK 17 installation directory and `ANDROID_HOME` to the Android SDK directory. OR, configure the SDK location in `local.properties` using `sdk.dir` if you want!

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

Copy the debug APK to the Android device, and then install it! Done!
