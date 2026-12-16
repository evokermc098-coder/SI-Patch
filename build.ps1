$ErrorActionPreference = "Stop"
$p = $PSScriptRoot
$tools = Join-Path (Split-Path $p -Parent) "tools"
$r8 = Join-Path $tools "r8.jar"
$apksig = Join-Path $tools "apksig.jar"
$apktool = Join-Path (Split-Path (Split-Path $p -Parent) -Parent) "samsung-clock-port\tools\apktool.jar"
$uber = Join-Path (Split-Path (Split-Path $p -Parent) -Parent) "samsung-clock-port\tools\uber-apk-signer.jar"
$outApk = Join-Path (Split-Path $p -Parent) "si-six-patcher.apk"

# 1. Build ext_helper.dex payload
$extTmp = Join-Path $p "build\ext_tmp"
Remove-Item -Recurse -Force $extTmp -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force "$extTmp\classes", "$extTmp\dex", "$p\res_apk\assets" | Out-Null
$extStubs = Get-ChildItem -Recurse -Filter "*.java" "$p\ext_stubs" | ForEach-Object { $_.FullName }
$extSrcs = Get-ChildItem -Recurse -Filter "*.java" "$p\ext_src" | ForEach-Object { $_.FullName }
javac --release 11 -d "$extTmp\classes" $extStubs $extSrcs
Remove-Item -Recurse -Force "$extTmp\classes\android", "$extTmp\classes\com\sec" -ErrorAction SilentlyContinue
$extCls = Get-ChildItem -Recurse -Filter "*.class" "$extTmp\classes" | ForEach-Object { $_.FullName }
java -cp $r8 com.android.tools.r8.D8 --min-api 28 --output "$extTmp\dex" $extCls
Copy-Item "$extTmp\dex\classes.dex" "$p\res_apk\assets\ext_helper.dex" -Force

# 2. Build base resources APK
java -jar $apktool b "$p\res_apk" -o "$p\build\res_base.apk"

# 3. Compile patcher sources and DEX
Remove-Item -Recurse -Force "$p\build\classes", "$p\build\dex" -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force "$p\build\classes", "$p\build\dex" | Out-Null
$cp = "$apksig;$p\libs\dexlib2_slim.jar"
$stubs = Get-ChildItem -Recurse -Filter "*.java" "$p\stubs" | ForEach-Object { $_.FullName }
$srcs = Get-ChildItem -Recurse -Filter "*.java" "$p\src" | ForEach-Object { $_.FullName }
javac --release 11 -cp $cp -d "$p\build\classes" $stubs $srcs
Remove-Item -Recurse -Force "$p\build\classes\android" -ErrorAction SilentlyContinue
$cls = Get-ChildItem -Recurse -Filter "*.class" "$p\build\classes" | ForEach-Object { $_.FullName }
java -cp $r8 com.android.tools.r8.D8 --min-api 26 --output "$p\build\dex" $cls $apksig "$p\libs\dexlib2_slim.jar"

# 4. Merge and sign
python -c "
import zipfile, glob, os
base = r'$p\build\res_base.apk'
out = r'$p\build\patcher_unsigned.apk'
dexes = sorted(glob.glob(r'$p\build\dex\classes*.dex'))
with zipfile.ZipFile(base) as zin, zipfile.ZipFile(out, 'w', zipfile.ZIP_DEFLATED) as zout:
    for info in zin.infolist():
        if info.filename.startswith('classes') and info.filename.endswith('.dex'):
            continue
        if info.filename == 'resources.arsc':
            zout.writestr(info, zin.read(info.filename), compress_type=zipfile.ZIP_STORED)
        else:
            zout.writestr(info, zin.read(info.filename))
    for d in dexes:
        zout.write(d, os.path.basename(d), compress_type=zipfile.ZIP_DEFLATED)
"
Remove-Item -Force "$p\build\patcher_unsigned-aligned-debugSigned.apk", "$p\build\patcher_unsigned-aligned-signed.apk", $outApk -ErrorAction SilentlyContinue
java -jar $uber --apks "$p\build\patcher_unsigned.apk" --out "$p\build" --ks "$p\uber_debug.keystore" --ksAlias androiddebugkey --ksPass android --ksKeyPass android
Move-Item "$p\build\patcher_unsigned-aligned-signed.apk" $outApk -Force
Write-Host "Built: $outApk"
