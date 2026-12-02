#!/usr/bin/env bash
set -euo pipefail

root="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
: "${ANDROID_NDK_HOME:?Set ANDROID_NDK_HOME to your Android NDK directory}"
case "$(uname -s)" in
    Linux) host=linux-x86_64 ;;
    Darwin) host=darwin-x86_64 ;;
    *) echo "Build Grox from Linux or macOS." >&2; exit 1 ;;
esac
ndk_bin="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/$host/bin"
export CARGO_TARGET_DIR="$root/build/cargo"

if [ "$#" -eq 0 ]; then
    set -- arm64-v8a armeabi-v7a x86 x86_64
fi

for abi in "$@"; do
    case "$abi" in
        arm64-v8a) target=aarch64-linux-android; compiler=aarch64-linux-android30-clang ;;
        armeabi-v7a) target=armv7-linux-androideabi; compiler=armv7a-linux-androideabi30-clang ;;
        x86) target=i686-linux-android; compiler=i686-linux-android30-clang ;;
        x86_64) target=x86_64-linux-android; compiler=x86_64-linux-android30-clang ;;
        *) echo "Unsupported Android ABI: $abi" >&2; exit 1 ;;
    esac
    key="${target//-/_}"
    upper_key="$(printf '%s' "$key" | tr '[:lower:]' '[:upper:]')"
    linker="$ndk_bin/$compiler"
    echo "Building Grox for $abi ($target)"
    env "CARGO_TARGET_${upper_key}_LINKER=$linker" "CC_$key=$linker" "AR_$key=$ndk_bin/llvm-ar" \
        cargo rustc --locked --release --target "$target" --manifest-path "$root/Cargo.toml" -- \
        -C link-arg=-Wl,-z,max-page-size=16384 -C link-arg=-Wl,-z,common-page-size=16384
    mkdir -p "$root/build/jni/$abi"
    install -m 0644 "$CARGO_TARGET_DIR/$target/release/libtfdroid_grox.so" \
        "$root/build/jni/$abi/libtfdroid_grox.so"
done
