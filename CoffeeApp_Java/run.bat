@echo off
chcp 65001 >nul
cd /d "%~dp0"
set "MVN=mvn"
if exist "C:\Maven\apache-maven-3.10.3\bin\mvn.cmd" set "MVN=C:\Maven\apache-maven-3.10.3\bin\mvn.cmd"
call "%MVN%" clean javafx:run
if errorlevel 1 (
  echo.
  echo Не удалось запустить приложение. Проверьте JDK 17 и подключение к Интернету при первой сборке.
  pause
)
