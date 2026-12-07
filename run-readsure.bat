@echo off
setlocal
cd /d "%~dp0"
title ReadSure
echo ==== ReadSure ====

where java >nul 2>nul
if errorlevel 1 (
  echo Java 17 is not installed or not on PATH.
  pause & exit /b 1
)

set PORT=8080
where mvn >nul 2>nul
if errorlevel 1 (
  if not exist target\readsure-1.0.0.jar (
    echo Maven is not installed, and the app is not built yet.
    pause & exit /b 1
  )
) else (
  echo Building the latest version, about 20 seconds...
  call mvn -q -B package -DskipTests
  if errorlevel 1 (
    echo Build failed. If ReadSure is already running in another window, close it and try again.
    pause & exit /b 1
  )
)

REM Optional: put your Gemini key in gemini.key (one line). That file is git-ignored.
if exist gemini.key set /p GEMINI_API_KEY=<gemini.key
if defined GEMINI_API_KEY (echo Mode: Gemini) else (echo Mode: Offline - rules + keyword search)

echo Opening http://localhost:%PORT% in your browser...
start "" /b cmd /c "timeout /t 12 >nul & start http://localhost:%PORT%"
echo Login: demo / demo123      Close this window to stop the app.
java -jar target\readsure-1.0.0.jar
pause
