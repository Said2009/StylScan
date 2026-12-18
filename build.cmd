@echo off
setlocal
cd /d "%~dp0"
if not exist build\classes mkdir build\classes
type nul > build\sources.txt
for %%F in (src\main\java\stylscan\*.java) do echo "src/main/java/stylscan/%%~nxF" >> build\sources.txt
javac -encoding UTF-8 -d build\classes @build\sources.txt
if errorlevel 1 exit /b 1
jar --create --file build\stylscan.jar --main-class stylscan.Main -C build\classes . -C src\main\resources .
if errorlevel 1 exit /b 1
echo Build complete.
