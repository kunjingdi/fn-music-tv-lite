#!/usr/bin/env bash
# 咔一下子音乐 · 轻装版（Android 4.0+）手工打包链路
#   aapt2 compile/link → javac → d8 → 塞 classes.dex → zipalign → apksigner
#
# 和 TV 版那套脚本同源，只有三处不同：
#   ① minSdk 14（Android 4.0），d8 --min-api 14
#   ② 没有 assets/www —— 这个版本一个网页都没有
#   ③ 独立签名证书 fnmusic-lite.keystore（包名 .lite，和 TV 版并存安装）
#
# 用法： export KS_PASS=你的签名密码 && bash build_apk.sh
set -e

cd "$(dirname "$0")"
PROJ="$PWD"
export JAVA_HOME="$PROJ/../飞牛音乐TV/tools/jdk-17.0.20.1+1"
export PATH="$JAVA_HOME/bin:$PATH"
SDK="$PROJ/../飞牛音乐TV/tools/sdk"
BT="$SDK/build-tools/34.0.0"

if [ ! -d "$BT" ]; then
  echo "!! 找不到构建工具：$BT" >&2
  echo "   轻装版复用 TV 版的 JDK17 + Android SDK（都在 ../飞牛音乐TV/tools 下），别删那个目录。" >&2
  exit 1
fi

# ⚠️ aapt2 在 Windows 上打不开含中文的目录，先复制到纯英文工作目录里编
WORK="/c/fntvbuild-lite/$(date +%H%M%S)"

MANIFEST="$PROJ/android/AndroidManifest.xml"
VERSION_CODE=$(grep -o 'android:versionCode="[0-9]*"' "$MANIFEST" | head -1 | grep -o '[0-9]*')
VERSION_NAME=$(grep -o 'android:versionName="[^"]*"' "$MANIFEST" | head -1 | sed 's/.*="//; s/"$//')
if [ -z "$VERSION_CODE" ] || [ -z "$VERSION_NAME" ]; then
  echo "!! 从 $MANIFEST 里读不到 versionCode / versionName" >&2
  exit 1
fi
APK_NAME="咔一下子音乐TV-轻装版-${VERSION_NAME}.apk"

: "${KS_PASS:?请先 export KS_PASS=你的签名密码}"
KS="$PROJ/fnmusic-lite.keystore"

echo "==> 版本 $VERSION_NAME (versionCode $VERSION_CODE) · minSdk 14"
echo "==> 0/7 准备纯英文工作目录 $WORK"
mkdir -p "$WORK/out/gen" "$WORK/out/classes" "$WORK/out/dex"
cp -r "$PROJ/android" "$WORK/android"
cp "$SDK/platforms/android-34/android.jar" "$WORK/android.jar"
AJAR="$WORK/android.jar"
SRC="$WORK/android"
OUT="$WORK/out"

cd "$WORK"

echo "==> 1/7 aapt2 编译资源"
"$BT/aapt2.exe" compile --dir "$SRC/res" -o "$OUT/res.zip" > /dev/null
mkdir -p "$OUT/flat"
python - "$OUT" <<'PY'
import sys, os, zipfile
out = sys.argv[1]
with zipfile.ZipFile(os.path.join(out, 'res.zip')) as z:
    z.extractall(os.path.join(out, 'flat'))
PY

echo "==> 2/7 aapt2 链接"
# compile 出来的 zip 不能直接给 link（会被当 overlay 包），必须逐个传 .flat
"$BT/aapt2.exe" link \
  -o "$OUT/base.apk" \
  -I "$AJAR" \
  --auto-add-overlay \
  --manifest "$SRC/AndroidManifest.xml" \
  --java "$OUT/gen" \
  --min-sdk-version 14 \
  --target-sdk-version 28 \
  --version-code "$VERSION_CODE" \
  --version-name "$VERSION_NAME" \
  "$OUT"/flat/*.flat

echo "==> 3/7 javac"
javac -encoding UTF-8 -source 8 -target 8 -nowarn \
  -bootclasspath "$AJAR" \
  -d "$OUT/classes" \
  "$SRC"/java/com/junze/fntv/lite/*.java \
  "$OUT"/gen/com/junze/fntv/lite/R.java

echo "==> 4/7 d8 转 dex（--min-api 14）"
jar cf "$OUT/classes.jar" -C "$OUT/classes" .
"$BT/d8.bat" --lib "$AJAR" --min-api 14 --output "$OUT/dex" "$OUT/classes.jar" > /dev/null

echo "==> 5/7 合成 APK"
python - "$OUT" <<'PY'
import sys, os, zipfile, shutil
out = sys.argv[1]
shutil.copyfile(os.path.join(out, 'base.apk'), os.path.join(out, 'app-raw.apk'))
with zipfile.ZipFile(os.path.join(out, 'app-raw.apk'), 'a', zipfile.ZIP_DEFLATED) as z:
    z.write(os.path.join(out, 'dex', 'classes.dex'), 'classes.dex')
print('   classes.dex 已写入')
PY

echo "==> 6/7 对齐 + 签名"
"$BT/zipalign.exe" -f -p 4 "$OUT/app-raw.apk" "$OUT/app-aligned.apk"

if [ ! -f "$KS" ]; then
  echo "   首次打包：生成签名证书 $(basename "$KS")（以后升级必须用同一个，务必单独备份）"
  keytool -genkeypair -keystore "$KS" -alias fntvlite -keyalg RSA -keysize 2048 \
    -validity 12000 -storepass "$KS_PASS" -keypass "$KS_PASS" \
    -dname "CN=KxyzMusicLite, OU=app, O=KxyzMusic, C=CN" > /dev/null 2>&1
fi

"$BT/apksigner.bat" sign \
  --ks "$KS" --ks-pass "pass:$KS_PASS" --key-pass "pass:$KS_PASS" \
  --v1-signing-enabled true --v2-signing-enabled true \
  --out "$WORK/$APK_NAME" "$OUT/app-aligned.apk"

echo "==> 7/7 校验"
"$BT/apksigner.bat" verify --print-certs "$WORK/$APK_NAME" | head -3
"$BT/aapt2.exe" dump badging "$WORK/$APK_NAME" | grep -E "^package:|sdkVersion" | head -3

cp "$WORK/$APK_NAME" "$PROJ/$APK_NAME"
ls -lh "$PROJ/$APK_NAME"
echo "==> 完成：$PROJ/$APK_NAME"
