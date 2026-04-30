@echo off
REM Script de compilation et d'exécution – Windows
REM Prérequis : JDK 17+ dans le PATH

echo === Simulateur de Trafic – Build Script (Windows) ===

where javac >nul 2>&1
IF ERRORLEVEL 1 (
    echo ERREUR : javac introuvable. Installez JDK 17+.
    echo Telechargez depuis https://adoptium.net/
    pause
    exit /b 1
)

set SRC_DIR=src\main\java
set OUT_DIR=out
set JAR_NAME=traffic-simulator.jar
set MAIN_CLASS=com.traffic.Main

if exist %OUT_DIR% rmdir /s /q %OUT_DIR%
mkdir %OUT_DIR%

echo Compilation...
dir /s /b %SRC_DIR%\*.java > sources.txt
javac --enable-preview --release 21 -d %OUT_DIR% @sources.txt
del sources.txt

echo Creation du JAR...
echo Manifest-Version: 1.0 > %OUT_DIR%\MANIFEST.MF
echo Main-Class: %MAIN_CLASS% >> %OUT_DIR%\MANIFEST.MF
jar cfm %JAR_NAME% %OUT_DIR%\MANIFEST.MF -C %OUT_DIR% .

echo.
echo Lancement...
java --enable-preview -jar %JAR_NAME%

pause
