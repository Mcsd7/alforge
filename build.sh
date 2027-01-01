#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"; TOOLS="$HOME/workspace/tools"; SDK="$TOOLS/android-sdk"; BT="$SDK/build-tools/34.0.0"; PLATFORM="$SDK/platforms/android-34/android.jar"; KOTLIN="$TOOLS/kotlin/kotlinc"; ZIG="$TOOLS/zig/zig"; NDK="$TOOLS/android-ndk-r27c"
export JAVA_HOME="$TOOLS/jdk17"; export PATH="$JAVA_HOME/bin:$PATH"
mkdir -p "$ROOT/build" "$ROOT/app/src/main/jniLibs/arm64-v8a"
if [[ ! -x "$KOTLIN/bin/kotlinc" ]]; then mkdir -p "$TOOLS/kotlin"; curl -L --fail --silent --show-error https://github.com/JetBrains/kotlin/releases/download/v2.0.21/kotlin-compiler-2.0.21.zip -o /tmp/offtec-kotlin.zip; unzip -oq /tmp/offtec-kotlin.zip -d "$TOOLS/kotlin"; fi
if [[ ! -x "$ZIG" ]]; then mkdir -p "$TOOLS/zig"; curl -L --fail --silent --show-error https://ziglang.org/download/0.13.0/zig-linux-x86_64-0.13.0.tar.xz -o /tmp/offtec-zig.tar.xz; tar -xJf /tmp/offtec-zig.tar.xz --strip-components=1 --no-same-owner -C "$TOOLS/zig"; fi
if [[ ! -d "$NDK/toolchains/llvm/prebuilt/linux-x86_64/sysroot" ]]; then
  NDKZIP="$TOOLS/android-ndk-r27c-linux.zip"
  if [[ ! -f "$NDKZIP" || "$(stat -c%s "$NDKZIP")" -lt 663000000 ]]; then curl -L --fail --silent --show-error https://dl.google.com/android/repository/android-ndk-r27c-linux.zip -o "$NDKZIP"; fi
  unzip -oq "$NDKZIP" -d "$TOOLS"
fi
[[ -f "$PLATFORM" ]] || { echo 'android-34 missing'; exit 1; }
echo '[1/6] PTY arm64'; SYSROOT="$NDK/toolchains/llvm/prebuilt/linux-x86_64/sysroot"; "$ZIG" cc -target aarch64-linux-android -c -O2 -D__ANDROID_API__=26 -isystem "$SYSROOT/usr/include" -isystem "$SYSROOT/usr/include/aarch64-linux-android" -I"$TOOLS/jdk17/include" -I"$TOOLS/jdk17/include/linux" "$ROOT/native/pty.c" -o "$ROOT/build/pty.o"; "$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/clang" --target=aarch64-linux-android26 --sysroot="$SYSROOT" -shared -fPIC "$ROOT/build/pty.o" -o "$ROOT/app/src/main/jniLibs/arm64-v8a/libpty.so"
"$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip" --strip-debug "$ROOT/app/src/main/jniLibs/arm64-v8a/libpty.so"
echo '[2/6] resources'; "$BT/aapt2" compile --dir "$ROOT/app/src/main/res" -o "$ROOT/build/res.zip"
"$BT/aapt2" link -o "$ROOT/build/base.apk" -I "$PLATFORM" --manifest "$ROOT/app/src/main/AndroidManifest.xml" --java "$ROOT/build/gen" --min-sdk-version 26 --target-sdk-version 28 --version-code "${ALFORGE_VC:-63}" --version-name "${ALFORGE_VN:-2.11.3-teste}" -A "$ROOT/app/src/main/assets" -R "$ROOT/build/res.zip"
echo '[3/6] Kotlin'; rm -rf "$ROOT/build/classes" "$ROOT/build/dex"; mkdir -p "$ROOT/build/classes"; find "$ROOT/app/src/main/java" "$ROOT/build/gen" -name '*.java' -print > "$ROOT/build/java.list"; javac -source 8 -target 8 -cp "$PLATFORM" -d "$ROOT/build/classes" @"$ROOT/build/java.list"
SRC="$ROOT/app/src/main/java"
if [[ "${ALFORGE_PUBLIC:-}" == 1 ]]; then
  SRC="$ROOT/build/src-public"; rm -rf "$SRC"; mkdir -p "$SRC"; cp -r "$ROOT/app/src/main/java/." "$SRC/"
  rm -f "$SRC/com/offtec/claudeterminal/SelfTest.kt"
  python3 - "$SRC" <<'PYEOF'
import pathlib,sys
for f in pathlib.Path(sys.argv[1]).rglob('*.kt'):
    lines=f.read_text().splitlines(True); out=[]; skip=False
    for ln in lines:
        if 'ALFORGE-TEST-ONLY-BEGIN' in ln: skip=True; continue
        if 'ALFORGE-TEST-ONLY-END' in ln: skip=False; continue
        if not skip: out.append(ln)
    f.write_text(''.join(out))
PYEOF
  if grep -rq SelfTest "$SRC"; then echo 'SelfTest vazou na build publica'; exit 1; fi
  echo '[publica] SelfTest removido das fontes'
fi
find "$SRC" -name '*.kt' -print > "$ROOT/build/kotlin.list"
"$KOTLIN/bin/kotlinc" -J-Xmx1g -jvm-target 1.8 -no-stdlib -classpath "$PLATFORM:$KOTLIN/lib/kotlin-stdlib.jar:$ROOT/build/classes:$ROOT/app/libs/xz-android.jar" -d "$ROOT/build/classes" @"$ROOT/build/kotlin.list"
echo '[4/6] dex'; mkdir -p "$ROOT/build/dex"; jar cf "$ROOT/build/classes.jar" -C "$ROOT/build/classes" .; "$BT/d8" --min-api 26 --lib "$PLATFORM" --output "$ROOT/build/dex" "$ROOT/build/classes.jar" "$KOTLIN/lib/kotlin-stdlib.jar" "$ROOT/app/libs/xz-android.jar"
cd "$ROOT/build"; zip -q -j base.apk dex/classes.dex; mkdir -p native/lib/arm64-v8a; cp "$ROOT/app/src/main/jniLibs/arm64-v8a/libpty.so" native/lib/arm64-v8a/; cd native; zip -q -r ../base.apk lib
cd "$ROOT/build"
mkdir -p "$ROOT/build/out"
if [[ "${1:-}" == release ]]; then
  REL="$HOME/workspace/tools/offtec-release.keystore"; PROPS="$HOME/workspace/tools/offtec-release.properties"; mkdir -p "$HOME/workspace/tools"
  if [[ ! -f "$REL" ]]; then
    if [[ ! -f "$PROPS" ]]; then PASS="$(od -An -N32 -tx1 /dev/urandom | tr -d ' \n')"; umask 077; printf 'storepass=%s\nkeypass=%s\n' "$PASS" "$PASS" > "$PROPS"; chmod 600 "$PROPS"; unset PASS; fi
    STORE="$(sed -n 's/^storepass=//p' "$PROPS")"; KEY="$(sed -n 's/^keypass=//p' "$PROPS")"
    keytool -genkeypair -keystore "$REL" -storepass "$STORE" -keypass "$KEY" -alias offtec -dname 'CN=OFFTEC Claude Terminal,O=OFFTEC,C=BR' -keyalg RSA -keysize 3072 -validity 10000 >/dev/null 2>&1; unset STORE KEY
  fi
  STORE="$(sed -n 's/^storepass=//p' "$PROPS")"; KEY="$(sed -n 's/^keypass=//p' "$PROPS")"; DEST=offtec-claude-terminal-release.apk
  "$BT/zipalign" -f 4 base.apk "out/$DEST.aligned"; "$BT/apksigner" sign --ks "$REL" --ks-pass "pass:$STORE" --key-pass "pass:$KEY" --out "out/$DEST" "out/$DEST.aligned"; unset STORE KEY
else
  KEY="$TOOLS/offtec-debug.keystore"; if [[ ! -f "$KEY" ]]; then keytool -genkeypair -keystore "$KEY" -storepass android -keypass android -alias androiddebugkey -dname 'CN=Android Debug,O=OFFTEC,C=BR' -keyalg RSA -keysize 2048 -validity 10000 >/dev/null 2>&1; fi
  "$BT/zipalign" -f 4 base.apk out/offtec-claude-terminal-debug-aligned.apk
  "$BT/apksigner" sign --ks "$KEY" --ks-pass pass:android --key-pass pass:android --out out/offtec-claude-terminal-debug.apk out/offtec-claude-terminal-debug-aligned.apk
  DEST=offtec-claude-terminal-debug.apk
fi
"$BT/apksigner" verify "out/$DEST" >/dev/null; cp "out/$DEST" "$ROOT/build/$DEST"
echo "APK: $ROOT/build/$DEST"
if [[ "${1:-}" == test ]]; then "$ROOT/tests/run-tests.sh"; fi
