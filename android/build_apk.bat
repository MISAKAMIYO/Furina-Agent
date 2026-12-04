@echo off
chcp 65001 >nul
setlocal
cd /d "%~dp0"

REM ============================================================
REM  构建 Android debug APK（工具链在 G 盘）
REM  JDK 17:        G:\\Android\\jdk\\jdk-17.0.13+11
REM  Android SDK:   G:\\Android\\Sdk
REM  Gradle 8.9:    G:\\Android\\gradle-8.9
REM  Gradle 缓存:   G:\\Android\\gradle-home
REM ============================================================

set "JAVA_HOME=G:\Android\jdk\jdk-17.0.13+11"
set "ANDROID_HOME=G:\Android\Sdk"
set "GRADLE_USER_HOME=G:\Android\gradle-home"

if not exist local.properties (
  echo sdk.dir=G\:\\Android\\Sdk> local.properties
)

call "G:\Android\gradle-8.9\bin\gradle.bat" assembleDebug --console=plain
if errorlevel 1 (
  echo.
  echo [build] 失败，看上面的 e: 行。
  pause
  exit /b 1
)

echo.
echo [build] 成功：app\build\outputs\apk\debug\app-debug.apk
endlocal
