@echo off
setlocal

call build.bat
if %ERRORLEVEL% NEQ 0 exit /b %ERRORLEVEL%

set JAVA_CMD=java
if exist "%JAVA_HOME%\bin\java.exe" (
    set JAVA_CMD="%JAVA_HOME%\bin\java.exe"
) else if exist "C:\Program Files\Java\jdk-17\bin\java.exe" (
    set JAVA_CMD="C:\Program Files\Java\jdk-17\bin\java.exe"
)

set PORT=8080
if not "%1"=="" set PORT=%1

echo [NAGRIQ] Starting Server on http://localhost:%PORT% ...
%JAVA_CMD% -cp "bin;lib/*" com.nagriq.Main %PORT%
endlocal
