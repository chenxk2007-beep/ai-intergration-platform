#!/usr/bin/env bash
# 构建后端 jar（Linux / Git Bash 可用）
set -e
cd "$(dirname "$0")/.."
mvn -q -DskipTests package
echo "构建完成，jar 在 target/ 下"
