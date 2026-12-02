#!/usr/bin/env bash
set -euo pipefail

root="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
cd "$root"

fail() { echo "Error: $*" >&2; exit 1; }

[[ $# -eq 0 ]] || fail "Run this script without arguments."

is_jdk17() {
    [[ -n "$1" && -x "$1/bin/java" && -x "$1/bin/javac" ]] &&
        [[ "$("$1/bin/java" -version 2>&1)" =~ version\ \"17([.\"-]) ]] &&
        [[ "$("$1/bin/javac" -version 2>&1)" =~ ^javac\ 17([.\ -]|$) ]]
}

if ! is_jdk17 "${JAVA_HOME:-}"; then
    for jdk in /usr/lib/jvm/*; do
        if is_jdk17 "$jdk"; then
            export JAVA_HOME="$jdk"
            break
        fi
    done
fi
is_jdk17 "${JAVA_HOME:-}" || fail "Install JDK 17 and set JAVA_HOME."
export JAVA_HOME
export PATH="$JAVA_HOME/bin:$PATH"

# Prefer the configured SDK, then the usual Linux SDK location.
if [[ -z "${ANDROID_HOME:-}" ]]; then
    ANDROID_HOME="${ANDROID_SDK_ROOT:-}"
fi
if [[ -z "$ANDROID_HOME" && -f local.properties ]]; then
    ANDROID_HOME="$(sed -n 's/^sdk\.dir=//p' local.properties | head -n 1)"
fi
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
[[ -d "$ANDROID_HOME/platforms/android-36" ]] || fail "Install Android SDK Platform 36 or set ANDROID_HOME."
build_tools="$ANDROID_HOME/build-tools/35.0.0"
[[ -x "$build_tools/apksigner" && -x "$build_tools/aapt" ]] || fail "Install Android Build Tools 35.0.0."

if [[ -z "${ANDROID_NDK_HOME:-}" ]]; then
    ANDROID_NDK_HOME="$(find "$ANDROID_HOME/ndk" -mindepth 1 -maxdepth 1 -type d 2>/dev/null | sort -V | tail -n 1)" || true
fi
export ANDROID_NDK_HOME
[[ -d "$ANDROID_NDK_HOME/toolchains/llvm/prebuilt" ]] || fail "Install an Android NDK or set ANDROID_NDK_HOME."

if ! command -v rustup >/dev/null 2>&1 && [[ -x "$HOME/.cargo/bin/rustup" ]]; then
    export PATH="$HOME/.cargo/bin:$PATH"
fi
for tool in rustup rustc cargo unzip; do
    command -v "$tool" >/dev/null 2>&1 || fail "Install $tool (Rust 1.88+ is required)."
done

targets=(aarch64-linux-android armv7-linux-androideabi i686-linux-android x86_64-linux-android)
installed="$(rustup target list --installed)"
missing=()
for target in "${targets[@]}"; do
    if ! grep -Fxq "$target" <<< "$installed"; then
        missing+=("$target")
    fi
done
if [[ ${#missing[@]} -gt 0 ]]; then
    rustup target add "${missing[@]}"
fi

echo 'Building Grox for all four Android ABIs...'
bash "$root/native/grox/build-android.sh"
echo 'Building universal Android APK with the local debug signing key...'
# Use release packaging without changing the project's debug-only manifest or signing setup.
init_dir="$(mktemp -d)"
trap 'rm -rf -- "$init_dir"' EXIT
cat > "$init_dir/personal-signing.gradle" <<'GRADLE'
allprojects { p ->
    p.pluginManager.withPlugin('com.android.application') {
        p.android.buildTypes.release.signingConfig = p.android.signingConfigs.debug
    }
}
GRADLE
"$root/gradlew" -p "$root" -I "$init_dir/personal-signing.gradle" :app:assembleRelease

apk="$root/app/build/outputs/apk/release/app-release.apk"
[[ -f "$apk" ]] || fail "Gradle did not produce the signed universal APK."
entries="$(unzip -Z1 "$apk")"
for abi in arm64-v8a armeabi-v7a x86 x86_64; do
    grep -Fxq "lib/$abi/libtfdroid_grox.so" <<< "$entries" || fail "Missing Grox library for $abi."
done
"$build_tools/apksigner" verify "$apk"
manifest="$("$build_tools/aapt" dump xmltree "$apk" AndroidManifest.xml)"
if grep -Eq 'android:testOnly.*0xffffffff' <<< "$manifest"; then
    fail "APK is marked test-only; a normal install would fail."
fi
mkdir -p "$root/dist"
cp "$apk" "$root/dist/TFDroid-universal.apk"
echo "APK ready: $root/dist/TFDroid-universal.apk"
