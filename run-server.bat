@echo off
REM Force console to UTF-8 (CP65001) so Chinese log output is readable.
REM Java 21 on Windows defaults stdout to native encoding (GBK), which garbles Chinese.
chcp 65001 >nul
cd /d "%~dp0"
call gradlew runServer
