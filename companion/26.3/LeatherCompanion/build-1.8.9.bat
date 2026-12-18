@echo off
setlocal

echo ===================================================
echo       Leather Companion 1.8.9 Mod Builder
echo ===================================================
echo.

:: 1. Set JAVA_HOME
if defined JAVA_HOME (
    set "JAVA_EXE=%JAVA_HOME%\bin\java.exe"
) else (
    set "JAVA_HOME=%APPDATA%\PrismLauncher\java\java-runtime-delta"
)
set "PATH=%JAVA_HOME%\bin;C:\Windows\System32\WindowsPowerShell\v1.0;%PATH%"

:: 2. Build in a TEMP directory
echo [INFO] Syncing workspace and bridge shims to TEMP directory...
set "TEMP_DIR=%TEMP%\LeatherCompanion189Build"
if exist "%TEMP_DIR%" rmdir /S /Q "%TEMP_DIR%"
mkdir "%TEMP_DIR%"

xcopy /E /I /Y /D src "%TEMP_DIR%\src" >nul
if exist "src\1.8.9\java" xcopy /E /I /Y "src\1.8.9\java" "%TEMP_DIR%\src\main\java" >nul
if exist "..\LeatherBridge-1.8.9\src" xcopy /E /I /Y /D "..\LeatherBridge-1.8.9\src" "%TEMP_DIR%\bridge-src" >nul
copy /Y build-1.8.9.gradle "%TEMP_DIR%\build.gradle" >nul
if exist gradle.properties copy /Y gradle.properties "%TEMP_DIR%\" >nul
if exist settings.gradle copy /Y settings.gradle "%TEMP_DIR%\" >nul
copy /Y gradlew.bat "%TEMP_DIR%\" >nul
xcopy /E /I /Y gradle "%TEMP_DIR%\gradle" >nul
if exist libs xcopy /E /I /Y libs "%TEMP_DIR%\libs" >nul

echo [INFO] Building LeatherCompanion-1.8.9 using Gradle...
cd /d "%TEMP_DIR%"
call "%TEMP_DIR%\gradlew.bat" --no-daemon remapJar

if %errorlevel% neq 0 (
    echo.
    echo [ERROR] Build failed! Check the output above.
    pause
    exit /b %errorlevel%
)

:: 3. Copy to local CDN and output folder
echo.
echo [INFO] Build successful!
echo Pushing LeatherCompanion-1.8.9.jar to local CDN assets...
cd /d "%~dp0"
if not exist "build\libs" mkdir "build\libs"
if exist "%TEMP_DIR%\build\libs\LeatherCompanion-1.8.9.jar" (
    copy /Y "%TEMP_DIR%\build\libs\LeatherCompanion-1.8.9.jar" "build\libs\LeatherCompanion-1.8.9.jar" >nul
)

if not exist "..\assets\mods\1.8.9" mkdir "..\assets\mods\1.8.9"
if exist "build\libs\LeatherCompanion-1.8.9.jar" (
    copy /Y "build\libs\LeatherCompanion-1.8.9.jar" "..\assets\mods\1.8.9\LeatherCompanion.jar" >nul
)

echo.
echo [INFO] Done. LeatherCompanion-1.8.9.jar ready!
pause
