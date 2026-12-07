@echo off
rem Start frontend dev server (port 5174). UI is always the latest code here.
cd /d %~dp0interview-frontend
echo [MOCK] starting frontend on http://localhost:5174 ...
call npm run dev
pause
