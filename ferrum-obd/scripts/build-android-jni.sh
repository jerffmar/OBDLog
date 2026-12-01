#!/usr/bin/env bash
set -euo pipefail

export DEBIAN_FRONTEND=noninteractive
apt-get update -qq
apt-get install -y -qq --no-install-recommends clang lld file >/dev/null

rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android

cat >/tmp/aarch64-clang <<'EOF'
#!/usr/bin/env bash
exec clang --target=aarch64-linux-android26 -fuse-ld=lld --sysroot=/ndk/sysroot \
  -L/ndk/sysroot/usr/lib/aarch64-linux-android/26 \
  -L/ndk/sysroot/usr/lib/aarch64-linux-android \
  -L/ndk/lib/clang/18/lib/linux/aarch64 \
  "$@" /ndk/lib/clang/18/lib/linux/libclang_rt.builtins-aarch64-android.a \
  -Wl,-z,max-page-size=16384
EOF

cat >/tmp/armv7a-clang <<'EOF'
#!/usr/bin/env bash
exec clang --target=armv7a-linux-androideabi26 -fuse-ld=lld --sysroot=/ndk/sysroot \
  -L/ndk/sysroot/usr/lib/arm-linux-androideabi/26 \
  -L/ndk/sysroot/usr/lib/arm-linux-androideabi \
  -L/ndk/lib/clang/18/lib/linux/arm \
  "$@" /ndk/lib/clang/18/lib/linux/libclang_rt.builtins-arm-android.a
EOF

cat >/tmp/x86_64-clang <<'EOF'
#!/usr/bin/env bash
exec clang --target=x86_64-linux-android26 -fuse-ld=lld --sysroot=/ndk/sysroot \
  -L/ndk/sysroot/usr/lib/x86_64-linux-android/26 \
  -L/ndk/sysroot/usr/lib/x86_64-linux-android \
  -L/ndk/lib/clang/18/lib/linux/x86_64 \
  "$@" /ndk/lib/clang/18/lib/linux/libclang_rt.builtins-x86_64-android.a \
  -Wl,-z,max-page-size=16384
EOF

chmod +x /tmp/aarch64-clang /tmp/armv7a-clang /tmp/x86_64-clang

export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER=/tmp/aarch64-clang
export CARGO_TARGET_ARMV7_LINUX_ANDROIDEABI_LINKER=/tmp/armv7a-clang
export CARGO_TARGET_X86_64_LINUX_ANDROID_LINKER=/tmp/x86_64-clang

cd /workspace/ferrum-obd
export CARGO_TARGET_DIR=/workspace/ferrum-obd/target-linux

cargo build --release -p ferrum-android-jni --target aarch64-linux-android
cargo build --release -p ferrum-android-jni --target armv7-linux-androideabi
cargo build --release -p ferrum-android-jni --target x86_64-linux-android

JNILIBS=/workspace/android-app/app/src/main/jniLibs
mkdir -p "$JNILIBS/arm64-v8a" "$JNILIBS/armeabi-v7a" "$JNILIBS/x86_64"

cp "$CARGO_TARGET_DIR/aarch64-linux-android/release/libferrum_android_jni.so" "$JNILIBS/arm64-v8a/libferrum_android_jni.so"
cp "$CARGO_TARGET_DIR/armv7-linux-androideabi/release/libferrum_android_jni.so" "$JNILIBS/armeabi-v7a/libferrum_android_jni.so"
cp "$CARGO_TARGET_DIR/x86_64-linux-android/release/libferrum_android_jni.so" "$JNILIBS/x86_64/libferrum_android_jni.so"

ls -lh "$JNILIBS"/*/libferrum_android_jni.so
file "$JNILIBS"/*/libferrum_android_jni.so
