#!/usr/bin/env bash
# 本地一键启动（开发模式）：起中间件（如果本机有 docker）+ 后端 8080 + 前端 5173
set -e
cd "$(dirname "$0")"

# 有 .env 就加载（DB_URL / ADMIN_TOKEN / LLM_API_KEY 等，见 .env.example）
if [ -f .env ]; then
  set -a; . ./.env; set +a
fi

if command -v docker >/dev/null 2>&1; then
  echo "[1/3] 启动中间件 MySQL / Redis / RabbitMQ ..."
  docker compose up -d mysql redis rabbitmq || echo "（docker 启动失败，请确认 MySQL/Redis 已手动启动）"
else
  echo "[1/3] 未检测到 docker，跳过中间件启动（请确认 MySQL/Redis 已在运行）"
fi

if [ ! -d web/node_modules ]; then
  echo "[2/3] 安装前端依赖 ..."
  (cd web && npm install)
fi

echo "[3/3] 启动后端(8080) + 前端(5173) ..."
if command -v mvn >/dev/null 2>&1; then MVN=mvn; else MVN=./mvnw; fi
$MVN -q spring-boot:run > backend.log 2>&1 &
(cd web && npm run dev) > frontend.log 2>&1 &

echo "后端日志: backend.log   前端日志: frontend.log"
echo "管理台: http://localhost:5173  管理员登录 admin-dev-token"
echo "按 Ctrl+C 退出日志跟踪（后台进程仍在运行）"
tail -f frontend.log
