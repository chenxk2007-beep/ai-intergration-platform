@echo off
chcp 65001 >nul
cd /d "%~dp0"

where docker >nul 2>nul
if %errorlevel%==0 (
  echo [1/3] 启动中间件 MySQL / Redis / RabbitMQ ...
  docker compose up -d mysql redis rabbitmq
) else (
  echo [1/3] 未检测到 docker，跳过中间件启动（请确认 MySQL/Redis 已在运行）
)

if not exist web\node_modules (
  echo [2/3] 安装前端依赖 ...
  pushd web
  call npm install
  popd
)

echo [3/3] 启动后端 (8080) + 前端 (5173) ...
where mvn >nul 2>nul
if errorlevel 1 (set "MVN=mvnw.cmd") else (set "MVN=mvn")
start "ai-backend" cmd /k "cd /d %~dp0 && call %MVN% -q spring-boot:run"
start "ai-frontend" cmd /k "cd /d %~dp0\web && npm run dev"
timeout /t 4 >nul
start http://localhost:5173
