@echo off
rem One-click: start backend + frontend, then open the app.
rem Close the two black windows to stop the services.
start "MOCK backend" cmd /k "cd /d %~dp0 && java -jar interview-backend\target\interview-backend-0.1.0.jar"
start "MOCK frontend" cmd /k "cd /d %~dp0interview-frontend && call npm run dev"
echo Waiting for servers to boot (about 15 seconds) ...
timeout /t 15 /nobreak >nul
start "" http://localhost:5174
echo.
echo [MOCK] Frontend: http://localhost:5174   (use this one)
echo [MOCK] Backend  : http://localhost:8081   (API only)
echo To stop: close the two black windows.
pause
