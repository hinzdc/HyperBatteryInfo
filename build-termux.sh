#!/data/data/com.termux/files/usr/bin/bash
# =============================================================================
# Hyper Battery Info — Build Script (Termux / Android on-device)
# Usage: bash build-termux.sh
# =============================================================================
set -e

SDK="/data/data/com.termux/files/home/android-sdk"
BUILD_TOOLS="$SDK/build-tools/34.0.0"
PLATFORM_JAR="$SDK/platforms/android-35/android.jar"
AAPT2="/data/data/com.termux/files/usr/bin/aapt2"
D8="bash $BUILD_TOOLS/d8"
APKSIGNER="bash $BUILD_TOOLS/apksigner"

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

if [ ! -f debug.keystore ]; then
  keytool -genkey -v -keystore debug.keystore \
    -alias androiddebugkey -storepass android -keypass android -keyalg RSA -keysize 2048 \
    -validity 10000 -dname "CN=Android Debug,O=Android,C=US"
fi

VERSION_NAME=$(grep -o 'android:versionName="[^"]*"' AndroidManifest.xml | cut -d'"' -f2)
APK_NAME="HyperBatteryInfo-v${VERSION_NAME}.apk"
APK_PATH="build/${APK_NAME}"

$APKSIGNER sign --ks debug.keystore --ks-pass pass:android --out "$APK_PATH" build/aligned.apk
$APKSIGNER verify "$APK_PATH"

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
echo "To install directly on-device (requires root):"
echo "  su -c \"pm install -r $APK_PATH\""
