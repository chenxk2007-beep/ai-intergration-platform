#!/usr/bin/env bash
# 启动后端 jar（Linux / Git Bash 可用）
set -e
cd "$(dirname "$0")/.."
JAR=$(ls target/*.jar 2>/dev/null | grep -v original | head -1)
[ -z "$JAR" ] && { echo "请先执行 scripts/build.sh"; exit 1; }
java -jar "$JAR"
