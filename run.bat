@echo off
setlocal
cd /d "%~dp0"

where javac >nul 2>nul
if errorlevel 1 (
  echo JDK haijapatikana. Sakinisha JDK 17 au mpya zaidi, kisha jaribu tena.
  pause
  exit /b 1
)

if not exist out mkdir out
javac --add-modules jdk.httpserver -d out src\main\java\ema\wifi\PortalServer.java
if errorlevel 1 (
  echo Java server haikuweza kutengenezwa.
  pause
  exit /b 1
)

set PORT=8081
echo EMA WiFi inaanza. Tumia anwani itakayoonekana hapa chini.
java --add-modules jdk.httpserver -cp out ema.wifi.PortalServer
if errorlevel 1 (
  echo.
  echo Server haikuwaka. Angalia ujumbe wa kosa hapo juu.
  pause
  exit /b 1
)
echo.
echo Server imesimama.
pause
