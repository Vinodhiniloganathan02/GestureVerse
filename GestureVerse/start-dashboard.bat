@echo off
setlocal
cd /d "%~dp0"

if exist ".env" (
    for /f "usebackq eol=# tokens=1,* delims==" %%A in (".env") do (
        if not "%%A"=="" set "%%A=%%B"
    )
)

if "%GESTUREVERSE_DB_PASSWORD%"=="" (
    set /p GESTUREVERSE_DB_PASSWORD=Enter MySQL password (leave blank if none): 
)

echo Starting GestureVerse Web Dashboard...
start "" "http://localhost:8080/"
java -cp "bin;C:\Users\lvino\Downloads\opencv\build\java\opencv-4140.jar;C:\Users\lvino\Downloads\onnxruntime-1.23.2.jar;C:\Users\lvino\Downloads\mysql-connector-j-9.7.0.jar" web.GestureVerseWebServer
