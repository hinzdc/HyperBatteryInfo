@echo off
REM =============================================================================
REM  Hyper Battery Info — Build Script (Windows)
REM  Usage: build.bat
REM =============================================================================
setlocal EnableDelayedExpansion

REM ---------------------------------------------------------------------------
REM  1. Locate Android SDK
REM ---------------------------------------------------------------------------
if defined ANDROID_HOME (
    set "SDK=%ANDROID_HOME%"
) else if exist "%LOCALAPPDATA%\Android\Sdk" (
    set "SDK=%LOCALAPPDATA%\Android\Sdk"
) else if exist "%USERPROFILE%\AppData\Local\Android\Sdk" (
    set "SDK=%USERPROFILE%\AppData\Local\Android\Sdk"
) else (
    echo ERROR: Android SDK not found.
    echo Set the ANDROID_HOME environment variable or install via Android Studio.
    exit /b 1
)
echo [INFO] Using Android SDK: %SDK%

REM ---------------------------------------------------------------------------
REM  2. Locate build-tools (pick the highest version available)
REM ---------------------------------------------------------------------------
set "BUILD_TOOLS_DIR=%SDK%\build-tools"
if not exist "%BUILD_TOOLS_DIR%" (
    echo ERROR: build-tools directory not found at %BUILD_TOOLS_DIR%
    exit /b 1
)

set "BUILD_TOOLS="
for /f "delims=" %%v in ('dir /b /ad "%BUILD_TOOLS_DIR%" 2^>nul ^| sort') do (
    set "BUILD_TOOLS=%%v"
)
if "%BUILD_TOOLS%"=="" (
    echo ERROR: No build-tools version found in %BUILD_TOOLS_DIR%
    exit /b 1
)
set "BT=%BUILD_TOOLS_DIR%\%BUILD_TOOLS%"
echo [INFO] Using build-tools: %BUILD_TOOLS%

REM ---------------------------------------------------------------------------
REM  3. Set tool paths
REM ---------------------------------------------------------------------------
set "PLATFORM_JAR=%SDK%\platforms\android-35\android.jar"
if not exist "%PLATFORM_JAR%" (
    echo ERROR: android-35 platform not found at %PLATFORM_JAR%
    echo Run: sdkmanager "platforms;android-35"
    exit /b 1
)

set "AAPT2=%BT%\aapt2.exe"
if not exist "%AAPT2%" (
    echo ERROR: aapt2.exe not found at %AAPT2%
    exit /b 1
)

set "D8=%BT%\d8.bat"
set "APKSIGNER=%BT%\apksigner.bat"

REM ---------------------------------------------------------------------------
REM  4. Build
REM ---------------------------------------------------------------------------
echo [1/5] Cleaning and preparing build directory...
if exist build rd /s /q build
mkdir build\classes build\dex build\apk

echo [2/5] Compiling resources with AAPT2...
"%AAPT2%" compile --dir res -o build\res.zip
if errorlevel 1 exit /b 1
"%AAPT2%" link -I "%PLATFORM_JAR%" --manifest AndroidManifest.xml --java src -o build\base_res.apk build\res.zip
if errorlevel 1 exit /b 1

echo [3/5] Compiling Java code with javac...
mkdir build\stubs_classes
dir /b /s stubs\*.java > build\stubs_src.txt
javac -cp "%PLATFORM_JAR%" -d build\stubs_classes @build\stubs_src.txt
if errorlevel 1 exit /b 1

dir /b /s src\*.java > build\sources.txt
javac -cp "%PLATFORM_JAR%;build\stubs_classes" -d build\classes @build\sources.txt
if errorlevel 1 exit /b 1

echo [4/5] Compiling DEX with D8 (excluding Xposed API stubs)...
dir /b /s build\classes\com\sargaverse\hyperbatteryinfo\*.class > build\classes.txt
set /p CLASSES_LIST=<build\classes.txt
call "%D8%" --output build\dex @build\classes.txt
if errorlevel 1 exit /b 1

echo [5/5] Packaging, aligning and signing APK...
python -c ^
"import zipfile;^
^
def pkg():^
    with zipfile.ZipFile('build/base_res.apk','r') as zi:^
        with zipfile.ZipFile('build/unsigned.apk','w') as zo:^
            [zo.writestr(i,zi.read(i.filename)) for i in zi.infolist()];^
            zo.write('build/dex/classes.dex','classes.dex');^
            zo.write('assets/xposed_init','assets/xposed_init')^
^
def align(src,dst,a=4):^
    with zipfile.ZipFile(src,'r') as zi:^
        with zipfile.ZipFile(dst,'w') as zo:^
            for i in zi.infolist():^
                d=zi.read(i.filename);^
                i.compress_type=zipfile.ZIP_STORED if i.filename=='resources.arsc' else i.compress_type;^
                i.extra=b'\x00'*((a-((zo.fp.tell()+30+len(i.filename.encode())%a))%a) if i.compress_type==zipfile.ZIP_STORED else 0);^
                zo.writestr(i,d)^
^
pkg();align('build/unsigned.apk','build/aligned.apk')"
if errorlevel 1 exit /b 1

REM Extract versionName from AndroidManifest.xml using PowerShell
for /f "delims=" %%v in ('powershell -NoProfile -Command "(Select-String -Path AndroidManifest.xml -Pattern 'android:versionName=""([^""]+)""').Matches[0].Groups[1].Value"') do (
    set "VERSION_NAME=%%v"
)
if "%VERSION_NAME%"=="" set "VERSION_NAME=unknown"

set "APK_NAME=HyperBatteryInfo-v%VERSION_NAME%.apk"
set "APK_PATH=build\%APK_NAME%"

set "RELEASE_PROPS=%HBI_RELEASE_PROPS%"
if "%RELEASE_PROPS%"=="" set "RELEASE_PROPS=%USERPROFILE%\.android\sargaverse-release.properties"

if /I not "%~1"=="--debug" if exist "%RELEASE_PROPS%" (
    echo [SIGN] Using production release keystore from %RELEASE_PROPS%
    for /f "usebackq tokens=1,* delims==" %%a in ("%RELEASE_PROPS%") do (
        if /I "%%a"=="storeFile" set "KS_FILE=%%b"
        if /I "%%a"=="keyAlias" set "KS_ALIAS=%%b"
    )
    powershell -NoProfile -Command "$p = Get-Content '%RELEASE_PROPS%' | Where-Object { $_ -match '=' } | ForEach-Object { $kv = $_ -split '=',2; @{ $kv[0].Trim() = $kv[1].Trim() } }; [System.IO.File]::WriteAllText('build\.ks_pass', $p['storePassword']); [System.IO.File]::WriteAllText('build\.key_pass', $p['keyPassword'])"
    call "%APKSIGNER%" sign --ks "%KS_FILE%" --ks-key-alias "%KS_ALIAS%" --ks-pass file:build\.ks_pass --key-pass file:build\.key_pass --out "%APK_PATH%" build\aligned.apk
    del /f /q build\.ks_pass build\.key_pass >nul 2>&1
    if errorlevel 1 exit /b 1
) else (
    echo [SIGN] Using debug.keystore (non-release build)
    if not exist debug.keystore (
        keytool -genkey -v -keystore debug.keystore ^
          -alias androiddebugkey -storepass android -keypass android -keyalg RSA -keysize 2048 ^
          -validity 10000 -dname "CN=Android Debug,O=Android,C=US"
        if errorlevel 1 exit /b 1
    )
    call "%APKSIGNER%" sign --ks debug.keystore --ks-pass pass:android --out "%APK_PATH%" build\aligned.apk
    if errorlevel 1 exit /b 1
)
call "%APKSIGNER%" verify --print-certs "%APK_PATH%"
if errorlevel 1 exit /b 1

REM Backup
for /f "tokens=1-3 delims=-/ " %%a in ('date /t') do set "BUILD_DATE=%%c-%%a-%%b"
for /f "tokens=1-2 delims=:." %%a in ('time /t') do set "BUILD_TIME=%%a%%b"
set "BACKUP_DIR=riwayat\%BUILD_DATE%"
if not exist "%BACKUP_DIR%" mkdir "%BACKUP_DIR%"
copy /y "%APK_PATH%" "%BACKUP_DIR%\HyperBatteryInfo-v%VERSION_NAME%_%BUILD_DATE%_%BUILD_TIME%.apk" >nul

echo.
echo SUCCESS! APK created at %APK_PATH%
echo BACKUP!  APK backed up to %BACKUP_DIR%
echo.
echo To install via ADB:
echo   adb install -r %APK_PATH%
endlocal
