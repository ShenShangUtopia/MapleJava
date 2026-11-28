@echo off
chcp 65001 >nul
cd /d "%~dp0"
java -jar MapleRoom-PC.jar
if errorlevel 1 (
  echo 无法启动，请确认已安装Java11或更高版本，并查看上方错误。
  pause
)
