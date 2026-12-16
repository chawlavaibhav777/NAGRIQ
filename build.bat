@echo off
setlocal

set JAVAC_CMD=javac
if exist "%JAVA_HOME%\bin\javac.exe" (
    set JAVAC_CMD="%JAVA_HOME%\bin\javac.exe"
) else if exist "C:\Program Files\Java\jdk-17\bin\javac.exe" (
    set JAVAC_CMD="C:\Program Files\Java\jdk-17\bin\javac.exe"
)

echo [NAGRIQ] Compiling Java backend using %JAVAC_CMD%...
if not exist "bin" mkdir bin
%JAVAC_CMD% -encoding UTF-8 -cp ".;lib/*" -d bin *.java
if %ERRORLEVEL% EQU 0 (
    echo [SUCCESS] Backend compiled successfully into bin\ with JDBC support!
) else (
    echo [ERROR] Compilation failed!
)
endlocal
