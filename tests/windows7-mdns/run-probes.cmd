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
  echo Running Java Native Image probe, IPv4 preference disabled...
  native\java-native-probe.exe -Djava.net.preferIPv4Stack=false java-native-default-report.txt >java-native-default-console.txt 2>&1
  echo Running Java Native Image probe, IPv4 preference enabled at startup...
  native\java-native-probe.exe -Djava.net.preferIPv4Stack=true java-native-ipv4-report.txt >java-native-ipv4-console.txt 2>&1
)
set "JAVA_EXE="
if not "%~1"=="" set "JAVA_EXE=%~1"
if not defined JAVA_EXE if exist "runtime\bin\java.exe" set "JAVA_EXE=%CD%\runtime\bin\java.exe"
if not defined JAVA_EXE if defined JAVA_HOME if exist "%JAVA_HOME%\bin\java.exe" set "JAVA_EXE=%JAVA_HOME%\bin\java.exe"
if not defined JAVA_EXE for /f "delims=" %%J in ('where java.exe 2^>nul') do if not defined JAVA_EXE set "JAVA_EXE=%%J"
if defined JAVA_EXE (
  echo Running Java JVM probe...
  "%JAVA_EXE%" -version >java-jvm-console.txt 2>&1
  "%JAVA_EXE%" -Djava.net.preferIPv4Stack=true -jar multicast-probe.jar java-jvm-report.txt >>java-jvm-console.txt 2>&1
) else (
  echo JVM test skipped. Pass a Java 21 or later java.exe path as first argument.
)
echo Finished. Send all *report.txt and *console.txt files.
echo If JVM reports class version 52, rerun with a Java 21+ executable as argument.
pause
