@echo off
cd /d "%~dp0\.."
if not exist "target\classes" (
    echo Compilation du projet Maven...
    call mvn compile
)
echo Lancement des 5 processus Java independants (Node-1 a Node-5)...
start "ChaosLab - Node-1" cmd /k "java -cp target\classes chaoslab.app.NodeMain Node-1"
start "ChaosLab - Node-2" cmd /k "java -cp target\classes chaoslab.app.NodeMain Node-2"
start "ChaosLab - Node-3" cmd /k "java -cp target\classes chaoslab.app.NodeMain Node-3"
start "ChaosLab - Node-4" cmd /k "java -cp target\classes chaoslab.app.NodeMain Node-4"
start "ChaosLab - Node-5" cmd /k "java -cp target\classes chaoslab.app.NodeMain Node-5"
