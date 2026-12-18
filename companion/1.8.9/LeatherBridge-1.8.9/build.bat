@echo off
setlocal

echo ===================================================
echo       Leather Bridge 1.8.9 Builder
echo ===================================================
echo.

:: 1. Locate Java JDK (supports JAVA_HOME, PrismLauncher JDK, or standard java)
if defined JAVA_HOME (
    set "JAVA_EXE=%JAVA_HOME%\bin\java.exe"
) else (
    set "JAVA_HOME=%APPDATA%\PrismLauncher\java\java-runtime-delta"
)
set "PATH=%JAVA_HOME%\bin;C:\Windows\System32\WindowsPowerShell\v1.0;%PATH%"

:: 2. Build in a TEMP directory to avoid Java '!' path bugs
echo [INFO] Syncing workspace to TEMP directory...
set "TEMP_DIR=%TEMP%\LeatherBridge189Build"
if exist "%TEMP_DIR%" rmdir /S /Q "%TEMP_DIR%"
mkdir "%TEMP_DIR%"

xcopy /E /I /Y /D src "%TEMP_DIR%\src" >nul
copy /Y build.gradle "%TEMP_DIR%\" >nul
if exist gradle.properties copy /Y gradle.properties "%TEMP_DIR%\" >nul
if exist settings.gradle copy /Y settings.gradle "%TEMP_DIR%\" >nul
copy /Y gradlew.bat "%TEMP_DIR%\" >nul
xcopy /E /I /Y gradle "%TEMP_DIR%\gradle" >nul

echo [INFO] Building LeatherBridge-1.8.9 using Gradle...
cd /d "%TEMP_DIR%"

if exist "%TEMP_DIR%\gradlew.bat" (
    call "%TEMP_DIR%\gradlew.bat" --no-daemon remapJar
) else if exist "..\LeatherBridge\gradlew.bat" (
    call "..\LeatherBridge\gradlew.bat" --no-daemon remapJar
) else (
    call gradle --no-daemon remapJar
)

if %errorlevel% neq 0 (
    echo.
    echo [ERROR] Build failed! Check the output above.
    pause
    exit /b %errorlevel%
)

:: 3. Copy output JAR to LeatherCompanion/libs and local CDN
echo.
echo [INFO] Build successful!
echo Pushing LeatherBridge-1.8.9.jar to LeatherCompanion/libs and the local CDN...
cd /d "%~dp0"
if not exist "build\libs" mkdir "build\libs"
if exist "%TEMP_DIR%\build\libs\LeatherBridge-1.8.9.jar" (
    copy /Y "%TEMP_DIR%\build\libs\LeatherBridge-1.8.9.jar" "build\libs\LeatherBridge-1.8.9.jar" >nul
)

if not exist "..\LeatherCompanion\libs" mkdir "..\LeatherCompanion\libs"
if exist "build\libs\LeatherBridge-1.8.9.jar" (
    copy /Y "build\libs\LeatherBridge-1.8.9.jar" "..\LeatherCompanion\libs\LeatherBridge-1.8.9.jar" >nul
)

if not exist "..\assets\mods\bridge" mkdir "..\assets\mods\bridge"
if exist "build\libs\LeatherBridge-1.8.9.jar" (
    copy /Y "build\libs\LeatherBridge-1.8.9.jar" "..\assets\mods\bridge\LeatherBridge-1.8.9.jar" >nul
)

if not exist "..\assets\mods\1.8.9" mkdir "..\assets\mods\1.8.9"
if exist "build\libs\LeatherBridge-1.8.9.jar" (
    copy /Y "build\libs\LeatherBridge-1.8.9.jar" "..\assets\mods\1.8.9\LeatherBridge.jar" >nul
)

echo.
echo [INFO] Done. LeatherBridge-1.8.9.jar ready!
pause
