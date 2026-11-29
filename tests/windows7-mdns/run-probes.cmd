@echo off
setlocal
cd /d "%~dp0"
set "ARCH=x86"
if /i "%PROCESSOR_ARCHITECTURE%"=="AMD64" set "ARCH=x64"
if /i "%PROCESSOR_ARCHITEW6432%"=="AMD64" set "ARCH=x64"
if /i "%PROCESSOR_ARCHITECTURE%"=="ARM64" set "ARCH=x64"
if /i "%PROCESSOR_ARCHITEW6432%"=="ARM64" set "ARCH=x64"
echo Running Winsock probe...
winsock-%ARCH%.exe winsock-report.txt
echo Winsock exit code: %errorlevel%
if /i "%ARCH%"=="x64" if exist "native\java-native-probe.exe" (
  echo Running Java Native Image probe...
  native\java-native-probe.exe java-native-report.txt >java-native-console.txt 2>&1
)
set "JAVA_EXE="
if not "%~1"=="" set "JAVA_EXE=%~1"
if not defined JAVA_EXE if defined JAVA_HOME if exist "%JAVA_HOME%\bin\java.exe" set "JAVA_EXE=%JAVA_HOME%\bin\java.exe"
if not defined JAVA_EXE for /f "delims=" %%J in ('where java.exe 2^>nul') do if not defined JAVA_EXE set "JAVA_EXE=%%J"
if defined JAVA_EXE (
  echo Running Java JVM probe...
  "%JAVA_EXE%" -Djava.net.preferIPv4Stack=true -jar multicast-probe.jar java-jvm-report.txt >java-jvm-console.txt 2>&1
) else (
  echo JVM test skipped. Pass a Java 21 or later java.exe path as first argument.
)
echo Finished. Send all *report.txt and *console.txt files.
pause
