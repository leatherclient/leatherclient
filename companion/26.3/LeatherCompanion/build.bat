@echo off
setlocal

echo ===================================================
echo       Leather Companion Mod Builder
echo ===================================================
echo.

:: 1. Set JAVA_HOME to the PrismLauncher JDK
set "JAVA_HOME=%APPDATA%\PrismLauncher\java\java-runtime-delta"

:: Fix PATH by adding Java AND the default Windows PowerShell path
set "PATH=%JAVA_HOME%\bin;C:\Windows\System32\WindowsPowerShell\v1.0;%PATH%"

if not exist "%JAVA_HOME%\bin\java.exe" (
    echo [ERROR] PrismLauncher Java not found!
    echo Please make sure the path is correct.
    pause
    exit /b 1
)

:: 2. Download Gradle Wrapper if missing
if not exist gradlew.bat (
    echo [INFO] Gradle Wrapper missing. Downloading from Fabric 1.21 template...
    
    if not exist gradle\wrapper mkdir gradle\wrapper
    
    powershell -Command "Invoke-WebRequest -Uri 'https://raw.githubusercontent.com/FabricMC/fabric-example-mod/1.20.1/gradle/wrapper/gradle-wrapper.properties' -OutFile 'gradle\wrapper\gradle-wrapper.properties'"
    powershell -Command "Invoke-WebRequest -Uri 'https://raw.githubusercontent.com/FabricMC/fabric-example-mod/1.20.1/gradle/wrapper/gradle-wrapper.jar' -OutFile 'gradle\wrapper\gradle-wrapper.jar'"
    powershell -Command "Invoke-WebRequest -Uri 'https://raw.githubusercontent.com/FabricMC/fabric-example-mod/1.20.1/gradlew.bat' -OutFile 'gradlew.bat'"
    
    echo [INFO] Download complete!
)

:: 3. Build the mod in a TEMP directory to avoid Java '!' path bugs
echo [INFO] Syncing workspace to TEMP directory...
set "TEMP_DIR=%TEMP%\LeatherCompanionBuild"
if exist "%TEMP_DIR%" rmdir /S /Q "%TEMP_DIR%"
mkdir "%TEMP_DIR%"

xcopy /E /I /Y /D src "%TEMP_DIR%\src" >nul
copy /Y build.gradle "%TEMP_DIR%\" >nul
copy /Y gradle.properties "%TEMP_DIR%\" >nul
copy /Y settings.gradle "%TEMP_DIR%\" >nul
copy /Y gradlew.bat "%TEMP_DIR%\" >nul
xcopy /E /I /Y /D gradle "%TEMP_DIR%\gradle" >nul
if exist libs xcopy /E /I /Y /D libs "%TEMP_DIR%\libs" >nul

echo [INFO] Building mod with Gradle (using cached Yarn mappings for fast build)...
cd /d "%TEMP_DIR%"
call "%TEMP_DIR%\gradlew.bat" --no-daemon build

if %errorlevel% neq 0 (
    echo.
    echo [ERROR] Build failed! Check the output above.
    pause
    exit /b %errorlevel%
)

:: 4. Copy to CDN
echo.
echo [INFO] Build successful!
echo Mod is compiled! Pushing to local CDN...
cd /d "%~dp0"
if not exist "build\libs" mkdir "build\libs"
copy /Y "%TEMP_DIR%\build\libs\LeatherCompanion.jar" "build\libs\LeatherCompanion.jar" >nul

if not exist "..\assets\mods\1.21.1" mkdir "..\assets\mods\1.21.1"
if exist "..\assets\mods\1.21.1\leathercompanion.jar" del /Q "..\assets\mods\1.21.1\leathercompanion.jar"
copy /Y "%TEMP_DIR%\build\libs\LeatherCompanion.jar" "..\assets\mods\1.21.1\LeatherCompanion.jar" >nul

if not exist "..\assets\mods\1.21-1.21.11" mkdir "..\assets\mods\1.21-1.21.11"
if exist "..\assets\mods\1.21-1.21.11\leathercompanion.jar" del /Q "..\assets\mods\1.21-1.21.11\leathercompanion.jar"
copy /Y "%TEMP_DIR%\build\libs\LeatherCompanion.jar" "..\assets\mods\1.21-1.21.11\LeatherCompanion.jar" >nul

:: 5. Update versions.json with bumped version number and fresh SHA1 hashes
echo.
echo [INFO] Updating SHA1 hashes and bumping version in versions.json...
powershell -NoProfile -ExecutionPolicy Bypass -Command "$jar='..\assets\mods\1.21.1\LeatherCompanion.jar'; $bridge='..\assets\mods\bridge\LeatherBridge.jar'; $vjson='..\assets\mods\versions.json'; if (Test-Path $jar) { $h=(Get-FileHash -Path $jar -Algorithm SHA1).Hash.ToLower(); $raw=Get-Content $vjson -Raw | ConvertFrom-Json; if ($raw.version -match '^(\d+)\.(\d+)$') { $raw.version = '' + $matches[1] + '.' + ([int]$matches[2] + 1) }; $raw.mods.LeatherCompanion.versions.'1.21.1'.sha1 = $h; if ($raw.mods.LeatherCompanion.versions.'1.21-1.21.11') { $raw.mods.LeatherCompanion.versions.'1.21-1.21.11'.sha1 = $h }; if (Test-Path $bridge) { $bh=(Get-FileHash -Path $bridge -Algorithm SHA1).Hash.ToLower(); $raw.mods.LeatherBridge.versions.'1.21.1'.sha1=$bh; $raw.mods.LeatherBridge.versions.'1.21-1.21.11'.sha1=$bh }; $raw | ConvertTo-Json -Depth 10 | Set-Content $vjson; Write-Host ('[SUCCESS] Auto-bumped versions.json to v' + $raw.version + ' with SHA1: ' + $h) }"

echo.
echo ===================================================
echo [SUCCESS] Mod pushed to CDN and versions.json updated!
echo ===================================================
echo.
pause
