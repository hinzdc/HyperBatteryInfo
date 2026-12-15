#!/usr/bin/env bash
# =============================================================================
# Hyper Battery Info — Build Script (macOS & Linux)
# Usage: bash build.sh
# =============================================================================
set -e

# ---------------------------------------------------------------------------
# 1. Detect OS and locate Android SDK
# ---------------------------------------------------------------------------
OS="$(uname -s)"

if [ "$OS" = "Darwin" ]; then
    # macOS: check common SDK locations
    if [ -n "$ANDROID_HOME" ] && [ -d "$ANDROID_HOME" ]; then
        SDK="$ANDROID_HOME"
    elif [ -d "$HOME/Library/Android/sdk" ]; then
        SDK="$HOME/Library/Android/sdk"
    elif [ -d "$HOME/Android/sdk" ]; then
        SDK="$HOME/Android/sdk"
    else
        echo "ERROR: Android SDK not found. Set ANDROID_HOME or install via Android Studio."
        exit 1
    fi
elif [ "$OS" = "Linux" ]; then
    if [ -n "$ANDROID_HOME" ] && [ -d "$ANDROID_HOME" ]; then
        SDK="$ANDROID_HOME"
    elif [ -d "$HOME/Android/Sdk" ]; then
        SDK="$HOME/Android/Sdk"
    elif [ -d "$HOME/android-sdk" ]; then
        SDK="$HOME/android-sdk"
    else
        echo "ERROR: Android SDK not found. Set ANDROID_HOME or install via sdkmanager."
        exit 1
    fi
else
    echo "ERROR: Unsupported OS: $OS. Use build-termux.sh on Android/Termux or build.bat on Windows."
    exit 1
fi

# ---------------------------------------------------------------------------
# 2. Locate build tools (pick highest version if multiple exist)
# ---------------------------------------------------------------------------
BUILD_TOOLS_DIR="$SDK/build-tools"
if [ ! -d "$BUILD_TOOLS_DIR" ]; then
    echo "ERROR: build-tools directory not found at $BUILD_TOOLS_DIR"
    exit 1
fi

BUILD_TOOLS="$(ls -1 "$BUILD_TOOLS_DIR" | sort -V | tail -n1)"
BUILD_TOOLS_PATH="$BUILD_TOOLS_DIR/$BUILD_TOOLS"
echo "[INFO] Using build-tools: $BUILD_TOOLS"

PLATFORM_JAR="$SDK/platforms/android-35/android.jar"
if [ ! -f "$PLATFORM_JAR" ]; then
    echo "ERROR: android-35 platform not found at $PLATFORM_JAR"
    exit 1
fi

# Locate aapt2 — prefer system package, fallback to build-tools
if command -v aapt2 &>/dev/null; then
    AAPT2="aapt2"
elif [ -f "$BUILD_TOOLS_PATH/aapt2" ]; then
    AAPT2="$BUILD_TOOLS_PATH/aapt2"
else
    echo "ERROR: aapt2 not found. Install via: sdkmanager 'build-tools;$BUILD_TOOLS'"
    exit 1
fi

D8="bash $BUILD_TOOLS_PATH/d8"
APKSIGNER="bash $BUILD_TOOLS_PATH/apksigner"

# ---------------------------------------------------------------------------
# 3. Build
# ---------------------------------------------------------------------------
echo "[1/5] Cleaning and preparing build directory..."
rm -rf build
mkdir -p build/classes build/dex build/apk

echo "[2/5] Compiling resources with AAPT2..."
$AAPT2 compile --dir res -o build/res.zip
$AAPT2 link -I "$PLATFORM_JAR" --manifest AndroidManifest.xml --java src -o build/base_res.apk build/res.zip

echo "[3/5] Compiling Java code with javac..."
mkdir -p build/stubs_classes
find stubs -name "*.java" > build/stubs_src.txt
javac -cp "$PLATFORM_JAR" -d build/stubs_classes @build/stubs_src.txt

find src -name "*.java" > build/sources.txt
javac -cp "$PLATFORM_JAR:build/stubs_classes" -d build/classes @build/sources.txt

echo "[4/5] Compiling DEX with D8 (excluding Xposed API stubs)..."
find build/classes/com/sargaverse/hyperbatteryinfo -name "*.class" > build/classes.txt
$D8 --output build/dex/ $(cat build/classes.txt)

echo "[5/5] Packaging, aligning and signing APK..."
python3 -c '
import zipfile

# 1. Package unsigned APK
with zipfile.ZipFile("build/base_res.apk", "r") as zin:
    with zipfile.ZipFile("build/unsigned.apk", "w") as zout:
        for item in zin.infolist():
            zout.writestr(item, zin.read(item.filename))
        zout.write("build/dex/classes.dex", "classes.dex")
        zout.write("assets/xposed_init", "assets/xposed_init")

# 2. Align resources.arsc to 4-byte boundary for Android 11+
def zipalign(in_apk, out_apk, alignment=4):
    with zipfile.ZipFile(in_apk, "r") as zin:
        with zipfile.ZipFile(out_apk, "w") as zout:
            for item in zin.infolist():
                data = zin.read(item.filename)
                if item.filename == "resources.arsc":
                    item.compress_type = zipfile.ZIP_STORED
                if item.compress_type == zipfile.ZIP_STORED:
                    cur_offset = zout.fp.tell()
                    header_size = 30 + len(item.filename.encode("utf-8"))
                    padding = (alignment - ((cur_offset + header_size) % alignment)) % alignment
                    item.extra = b"\x00" * padding
                else:
                    item.extra = b""
                zout.writestr(item, data)

zipalign("build/unsigned.apk", "build/aligned.apk")
'

VERSION_NAME=$(grep -o 'android:versionName="[^"]*"' AndroidManifest.xml | cut -d'"' -f2)
APK_NAME="HyperBatteryInfo-v${VERSION_NAME}.apk"
APK_PATH="build/${APK_NAME}"

BUILD_MODE="${HBI_BUILD_TYPE:-auto}"
if [ "${1:-}" = "--debug" ]; then BUILD_MODE="debug"; fi
if [ "${1:-}" = "--release" ]; then BUILD_MODE="release"; fi

RELEASE_PROPS="${HBI_RELEASE_PROPS:-$HOME/.android/sargaverse-release.properties}"
cleanup_passfiles() {
  rm -f build/.ks_pass build/.key_pass
}
trap cleanup_passfiles EXIT

if [ "$BUILD_MODE" != "debug" ] && [ -f "$RELEASE_PROPS" ]; then
  echo "[SIGN] Using production release keystore from $RELEASE_PROPS"
  python3 - "$RELEASE_PROPS" << 'PY'
import sys, os
props = {}
with open(sys.argv[1], "r", encoding="utf-8") as f:
    for line in f:
        line = line.strip()
        if line and not line.startswith("#") and "=" in line:
            k, v = line.split("=", 1)
            props[k.strip()] = v.strip()
for req in ("storeFile", "storePassword", "keyAlias", "keyPassword"):
    if req not in props or not props[req]:
        raise SystemExit(f"Missing {req} in {sys.argv[1]}")
with open("build/.ks_pass", "w", encoding="utf-8") as f:
    f.write(props["storePassword"])
os.chmod("build/.ks_pass", 0o600)
with open("build/.key_pass", "w", encoding="utf-8") as f:
    f.write(props["keyPassword"])
os.chmod("build/.key_pass", 0o600)
PY
  KS_FILE=$(grep -m1 '^storeFile=' "$RELEASE_PROPS" | cut -d'=' -f2- | tr -d '\r')
  KS_ALIAS=$(grep -m1 '^keyAlias=' "$RELEASE_PROPS" | cut -d'=' -f2- | tr -d '\r')
  $APKSIGNER sign --ks "$KS_FILE" --ks-key-alias "$KS_ALIAS" --ks-pass file:build/.ks_pass --key-pass file:build/.key_pass --out "$APK_PATH" build/aligned.apk
  cleanup_passfiles
else
  if [ "$BUILD_MODE" = "release" ]; then
    echo "ERROR: Release signing requested but $RELEASE_PROPS was not found." >&2
    exit 1
  fi
  echo "[SIGN] Using debug.keystore (non-release build)"
  if [ ! -f debug.keystore ]; then
    keytool -genkey -v -keystore debug.keystore \
      -alias androiddebugkey -storepass android -keypass android -keyalg RSA -keysize 2048 \
      -validity 10000 -dname "CN=Android Debug,O=Android,C=US"
  fi
  $APKSIGNER sign --ks debug.keystore --ks-pass pass:android --out "$APK_PATH" build/aligned.apk
fi

$APKSIGNER verify --print-certs "$APK_PATH"
(cd build && sha256sum "$APK_NAME" > "${APK_NAME}.sha256")

BUILD_DATE=$(date +%Y-%m-%d)
BUILD_TIMESTAMP=$(date +%Y-%m-%d_%H-%M-%S)
BACKUP_DIR="riwayat/$BUILD_DATE"
BACKUP_APK="$BACKUP_DIR/HyperBatteryInfo-v${VERSION_NAME}_${BUILD_TIMESTAMP}.apk"
mkdir -p "$BACKUP_DIR"
cp "$APK_PATH" "$BACKUP_APK"

echo ""
echo "SUCCESS! APK created at $APK_PATH"
echo "BACKUP!  APK backed up to $BACKUP_APK"
echo ""
echo "To install via ADB:"
echo "  adb install -r $APK_PATH"
