@echo off
setlocal
cd /d "%~dp0"
call gradlew.bat assembleRelease
if errorlevel 1 (
    pause
    exit /b 1
)
echo.
echo APK: app\build\outputs\apk\release\app-release.apk
pause
