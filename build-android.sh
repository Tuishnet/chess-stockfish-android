#!/bin/zsh
# Сборка Android-версии: Rust-бэкенд под arm64 + приложение на Kotlin/Compose.
# Результат: Шахматы-<версия>.apk в папке проекта (версия — versionName в android/app/build.gradle.kts)
# Установить на подключённый телефон: ./build-android.sh install
set -e
cd "$(dirname "$0")"

SDK="$HOME/Library/Android/sdk"
NDK="$SDK/ndk/30.0.16248370"
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$NDK/toolchains/llvm/prebuilt/darwin-x86_64/bin/aarch64-linux-android29-clang"

LIBS=android/app/src/main/jniLibs/arm64-v8a
RES=android/app/src/main/res

# 1. Rust-бэкенд (тот же код, что и для Mac). Stockfish уже лежит в $LIBS/libstockfish.so —
#    это официальная сборка stockfish-android-arm64-universal с GitHub Stockfish.
cargo build --release --target aarch64-linux-android --manifest-path backend/Cargo.toml
cp backend/target/aarch64-linux-android/release/chess-backend "$LIBS/libchessbackend.so"

# 2. Картинки фигур и иконка (рисуются один раз)
[[ -f $RES/drawable-nodpi/w_k.png ]] || swift icon/make_pieces.swift $RES/drawable-nodpi
[[ -f $RES/drawable-nodpi/ic_launcher_foreground.png ]] || swift icon/make_android_icon.swift $RES/drawable-nodpi

# 3. APK
(cd android && ./gradlew --quiet assembleRelease)
VERSION=$(sed -n 's/.*versionName = "\(.*\)".*/\1/p' android/app/build.gradle.kts)
APK="Шахматы-$VERSION.apk"
cp android/app/build/outputs/apk/release/app-release.apk "$APK"
echo "Готово: $(pwd)/$APK"

if [[ "$1" == "install" ]]; then
  adb install -r "$APK"
  adb shell am start -n lv.misha.chess/.MainActivity
fi
