@echo off
REM Build wrapper for AI agents: writes progress to .build-status.txt and full log
REM to .build-log.txt so the result can be polled with quick commands.
cd /d "%~dp0"
del .build-log.txt >nul 2>&1
echo BUILD RUNNING > .build-status.txt
call .\gradlew.bat build > .build-log.txt 2>&1
echo === BUILD EXIT CODE: %ERRORLEVEL% === >> .build-log.txt
if "%ERRORLEVEL%"=="0" (
    echo BUILD SUCCESSFUL > .build-status.txt
) else (
    echo BUILD FAILED > .build-status.txt
)
type .build-status.txt
