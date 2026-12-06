@echo off
if "%~1"=="" (
    echo Usage: start-node.bat Node-1^|Node-2^|Node-3^|Node-4^|Node-5
    exit /b 1
)
cd /d "%~dp0\.."
if not exist "target\classes" (
    echo Compilation du projet Maven...
    call mvn compile
)
echo Demarrage du processus independant %~1...
java -cp "target\classes" chaoslab.app.NodeMain %~1
pause
