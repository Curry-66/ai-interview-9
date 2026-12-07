@echo off
rem Start backend (port 8081). Reads DEEPSEEK_API_KEY from your user environment.
cd /d %~dp0
echo [MOCK] starting backend on http://localhost:8081 ...
java -jar interview-backend\target\interview-backend-0.1.0.jar
pause
