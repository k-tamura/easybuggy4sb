@echo off
REM EasyBuggy Boot - standalone launcher (Windows)
REM Runs ROOT.war with the bundled Java 8 JRE. No system Java installation required.
setlocal
cd /d "%~dp0"
if not exist logs mkdir logs
if not exist data mkdir data

if "%HTTPS_PORT%"=="" set HTTPS_PORT=8443
if "%HTTP_PORT%"=="" set HTTP_PORT=8080

echo Starting EasyBuggy Boot (standalone, embedded Derby)...
echo   Open:  https://localhost:%HTTPS_PORT%/   (self-signed cert: accept the browser warning)
echo   Stop:  close this window or press Ctrl+C
echo.

".\jre\bin\java.exe" ^
  -XX:MaxMetaspaceSize=128m -XX:CompressedClassSpaceSize=16m ^
  -Xmx256m -XX:MaxDirectMemorySize=90m -XX:+UseParallelGC ^
  -XX:+HeapDumpOnOutOfMemoryError -XX:HeapDumpPath=logs/ ^
  -Dderby.stream.error.file=logs/derby.log ^
  -Dport=%HTTPS_PORT% -Dhttp.port=%HTTP_PORT% ^
  -ea ^
  -jar ROOT.war

endlocal
