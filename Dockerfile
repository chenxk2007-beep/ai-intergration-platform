# =====================================================================
# 多阶段构建：一个镜像同时包含 后端 + 前端
#   前端 dist 打进 Spring Boot 的 src/main/resources/static → 由 8080 同端口托管
# 用法：docker compose up -d --build  → 浏览器访问 http://localhost:8080
# =====================================================================

# ---------- 1. 构建前端（Vue3 + Vite） ----------
FROM node:22-alpine AS web-builder
WORKDIR /build/web
COPY web/package*.json ./
RUN npm ci --no-audit --no-fund --registry=https://registry.npmmirror.com
COPY web/ ./
RUN npm run build

# ---------- 2. 构建后端（Maven + JDK21），并把前端 dist 放进 static/ ----------
FROM maven:3.9-eclipse-temurin-21 AS backend-builder
WORKDIR /build
COPY docker/maven-settings.xml /root/.m2/settings.xml
COPY pom.xml ./
RUN mvn -q -B dependency:go-offline || true
COPY src ./src
COPY --from=web-builder /build/web/dist ./src/main/resources/static
RUN mvn -q -B -DskipTests package \
    && cp $(ls target/*.jar | grep -v original | head -1) /build/app.jar

# ---------- 3. 运行（JRE 单进程，8080 同时提供页面 + API） ----------
FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=backend-builder /build/app.jar /app/app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
