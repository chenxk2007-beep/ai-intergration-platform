# ai-intergration-platform · 前端（web/）

Vue 3 + Vite + TypeScript + Element Plus + Vue Router + Pinia + Axios

## 启动

```bash
npm install
npm run dev      # http://localhost:5173（/api 代理到 http://localhost:8080）
npm run build    # vue-tsc 类型检查 + vite build
```

## 入口

| 入口 | 页面 | 凭证 |
| --- | --- | --- |
| `/admin/login` | 管理员：密钥管理 / 调用日志 / 任务管理 | `X-Admin-Token`（默认 `admin-dev-token`） |
| `/play/login` | 业务方：对话调试台 / 我的任务 | `X-Api-Key`（虚拟密钥 `sk-...`，管理台新建） |

凭证存 `sessionStorage`；每次进入页面由路由守卫调后端接口验证（401 → 回登录页）。
