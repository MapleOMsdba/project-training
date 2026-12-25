@echo off
setlocal
cd /d "%~dp0"

where java >nul 2>nul
if errorlevel 1 (
  echo [ClassLens] Java 21 is required. Install Eclipse Temurin 21 JDK first.
  pause
  exit /b 1
)

echo Starting ClassLens backend on http://localhost:8080 ...
echo Demo account: teacher1 / Demo@12345
java -jar "target\classlens-backend-0.2.0.jar" %*
if errorlevel 1 pause
