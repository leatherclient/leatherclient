@echo off
setlocal

echo ===================================================
echo       Leather Auth Bridge Plugin Builder
echo ===================================================
echo.

:: 1. Set JAVA_HOME to the PrismLauncher JDK (same one the client build uses)
set "JAVA_HOME=%APPDATA%\PrismLauncher\java\java-runtime-delta"
set "PATH=%JAVA_HOME%\bin;C:\Windows\System32\WindowsPowerShell\v1.0;%PATH%"

if not exist "%JAVA_HOME%\bin\java.exe" (
    echo [ERROR] PrismLauncher Java not found!
    echo Please make sure the path is correct.
    pause
    exit /b 1
)

:: 2. Build in a TEMP directory - this repo's path has "!" in it, which breaks Gradle/Loom's
:: zip-filesystem handling the same way it does for LeatherCompanion and LeatherBridge.
echo.
echo [INFO] Stopping any background Gradle daemons to release file locks...
if exist gradlew.bat call ".\gradlew.bat" --stop

echo [INFO] Copying workspace to TEMP to avoid Java path bugs...
set "TEMP_DIR=%TEMP%\LeatherAuthBridgeBuild"
if exist "%TEMP_DIR%" rmdir /s /q "%TEMP_DIR%"
mkdir "%TEMP_DIR%"

xcopy /E /I /Y src "%TEMP_DIR%\src" >nul
copy /Y build.gradle "%TEMP_DIR%\" >nul
copy /Y settings.gradle "%TEMP_DIR%\" >nul
copy /Y gradlew.bat "%TEMP_DIR%\" >nul
xcopy /E /I /Y gradle "%TEMP_DIR%\gradle" >nul

echo [INFO] Building the plugin using Gradle...
cd /d "%TEMP_DIR%"
call "%TEMP_DIR%\gradlew.bat" build

if %errorlevel% neq 0 (
    echo.
    echo [ERROR] Build failed! Check the output above.
    pause
    exit /b %errorlevel%
)

:: 3. Copy the jar to a predictable location
echo.
echo [INFO] Build successful!
cd /d "%~dp0"
if not exist "%~dp0build" mkdir "%~dp0build"
copy /Y "%TEMP_DIR%\build\libs\LeatherAuthBridge.jar" "%~dp0build\LeatherAuthBridge.jar" >nul

echo Plugin jar ready at build\LeatherAuthBridge.jar
echo Copy it into your Paper server's plugins\ folder.
echo.
pause
