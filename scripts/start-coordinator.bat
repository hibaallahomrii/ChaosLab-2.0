@echo off
cd /d "%~dp0\.."
if not exist "target\classes" (
    echo Compilation du projet Maven...
    call mvn compile
)
echo Demarrage du Coordinateur ChaosLab (UDP + RMI + JMS)...
java -cp "target\classes;target\lib\*" chaoslab.app.CoordinatorMain
pause
