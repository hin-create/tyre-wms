@echo off
chcp 65001 >nul
cd /d "%~dp0"

echo ============================================
echo   TYRE WMS - Tyre Warehouse Management
echo ============================================
echo.

where javac >nul 2>nul
if errorlevel 1 (
    echo [ERROR] javac not found. Please install JDK 17 or later.
    pause
    exit /b 1
)

if not exist "classes" mkdir "classes"

echo [1/2] Compiling Java sources ...
javac -encoding UTF-8 -cp "lib\h2-2.2.224.jar" -d classes src\*.java
if errorlevel 1 (
    echo [ERROR] Compilation failed.
    pause
    exit /b 1
)

echo [2/2] Starting server at http://localhost:8080
echo       First run creates the database and sample data automatically.
echo       Close this window to stop the server.
echo.
java -Dfile.encoding=UTF-8 -cp "classes;lib\h2-2.2.224.jar" Main 8080 --open

pause
