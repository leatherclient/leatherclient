@echo off
setlocal

echo ===================================================
echo       Leather Bridge Builder
echo ===================================================
echo.

:: 1. Set JAVA_HOME to the PrismLauncher JDK (same one LeatherCompanion's build.bat uses)
set "JAVA_HOME=%APPDATA%\PrismLauncher\java\java-runtime-delta"

:: Fix PATH by adding Java AND the default Windows PowerShell path
set "PATH=%JAVA_HOME%\bin;C:\Windows\System32\WindowsPowerShell\v1.0;%PATH%"

if not exist "%JAVA_HOME%\bin\java.exe" (
    echo [ERROR] PrismLauncher Java not found!
    echo Please make sure the path is correct.
    pause
    exit /b 1
)

:: 2. Build in a TEMP directory to avoid Java '!' path bugs
echo [INFO] Syncing workspace to TEMP directory...
set "TEMP_DIR=%TEMP%\LeatherBridgeBuild"
if exist "%TEMP_DIR%" rmdir /S /Q "%TEMP_DIR%"
mkdir "%TEMP_DIR%"

xcopy /E /I /Y /D src "%TEMP_DIR%\src" >nul
copy /Y build.gradle "%TEMP_DIR%\" >nul
copy /Y gradle.properties "%TEMP_DIR%\" >nul
if exist settings.gradle copy /Y settings.gradle "%TEMP_DIR%\" >nul
copy /Y gradlew.bat "%TEMP_DIR%\" >nul
xcopy /E /I /Y /D gradle "%TEMP_DIR%\gradle" >nul

echo [INFO] Building LeatherBridge using Gradle...
cd /d "%TEMP_DIR%"
call "%TEMP_DIR%\gradlew.bat" --no-daemon remapJar

if %errorlevel% neq 0 (
    echo.
    echo [ERROR] Build failed! Check the output above.
    pause
    exit /b %errorlevel%
)

:: 3. Push the jar everywhere it needs to be: LeatherCompanion compiles against libs/, and
:: players actually download it from the CDN assets path via download_leather_bridge in Rust.
echo.
echo [INFO] Build successful!
echo Pushing LeatherBridge.jar to LeatherCompanion/libs and the local CDN...
cd /d "%~dp0"
if not exist "build\libs" mkdir "build\libs"
copy /Y "%TEMP_DIR%\build\libs\LeatherBridge.jar" "build\libs\LeatherBridge.jar" >nul

if not exist "..\LeatherCompanion\libs" mkdir "..\LeatherCompanion\libs"
copy /Y "%TEMP_DIR%\build\libs\LeatherBridge.jar" "..\LeatherCompanion\libs\LeatherBridge.jar" >nul

if not exist "..\assets\mods\bridge" mkdir "..\assets\mods\bridge"
copy /Y "%TEMP_DIR%\build\libs\LeatherBridge.jar" "..\assets\mods\bridge\LeatherBridge.jar" >nul

echo.
echo [INFO] Done. LeatherCompanion/libs and the CDN both have the new LeatherBridge.jar.
echo Now rebuild LeatherCompanion so it picks up the new bridge.
pause
