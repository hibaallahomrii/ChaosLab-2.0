@echo off
cd /d "%~dp0\.."
echo Lancement de l'interface graphique JavaFX ChaosLab...
call mvn javafx:run
pause
