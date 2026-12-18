@echo off
setlocal

echo ===================================================
echo       Leather Bridge 1.8.9 Mod Builder
echo ===================================================
echo.

if defined JAVA_HOME (
    set "JAVA_EXE=%JAVA_HOME%\bin\java.exe"
) else (
    set "JAVA_HOME=%APPDATA%\PrismLauncher\java\java-runtime-delta"
)
set "PATH=%JAVA_HOME%\bin;C:\Windows\System32\WindowsPowerShell\v1.0;%PATH%"

set "TEMP_DIR=%TEMP%\LeatherBridge189Build"
if exist "%TEMP_DIR%" rmdir /S /Q "%TEMP_DIR%"
mkdir "%TEMP_DIR%"

xcopy /E /I /Y /D src "%TEMP_DIR%\src" >nul
copy /Y build.gradle "%TEMP_DIR%\build.gradle" >nul
if exist gradle.properties copy /Y gradle.properties "%TEMP_DIR%\" >nul
if exist settings.gradle copy /Y settings.gradle "%TEMP_DIR%\" >nul
copy /Y gradlew.bat "%TEMP_DIR%\" >nul
xcopy /E /I /Y gradle "%TEMP_DIR%\gradle" >nul

cd /d "%TEMP_DIR%"

echo [INFO] Building LeatherBridge-1.8.9 using Gradle...
call gradlew.bat remapJar --no-daemon

if %ERRORLEVEL% NEQ 0 (
    echo.
    echo [ERROR] Build failed! Check the output above.
    pause
    exit /b %ERRORLEVEL%
)

echo.
echo [INFO] Build successful!
copy /Y "%TEMP_DIR%\build\libs\LeatherBridge-1.8.9.jar" "%~dp0build\libs\LeatherBridge-1.8.9.jar" >nul
echo Done. LeatherBridge-1.8.9.jar ready!
