# 04 · 调试台（Chat Playground）

> 版本：v1.0（2026-12-21 已确认）
> 对应页面：调试台（管理员 / 业务开发者用来试 `/api/v1/chat` 接口）
> 路径前缀：`/api/v1/chat`

## 0. 功能清单（页面视角）

| 动作 | 接口 | 说明 |
| --- | --- | --- |
| 普通对话 | `POST /api/v1/chat` | 等模型全部生成完，一次性返回 |
| 流式对话 | `POST /api/v1/chat/stream` | 边生成边推（SSE），终态停止 |
| 获取可用模型列表 | `GET /api/v1/models` | 调试台“模型选择”下拉框的选项来源 |

## 1. 数据结构

### 1.1 `ChatMessage`

| 字段 | 类型 | 说明 | 约束 |
| --- | --- | --- | --- |
| `role` | string | 消息角色 | `system` / `user` / `assistant` |
| `content` | string | 消息内容 | 非空 |

### 1.2 `ChatRequest`（两个对话接口共用请求体）

| 字段 | 类型 | 必填 | 默认值 | 说明 / 约束 |
| --- | --- | --- | --- | --- |
| `messages` | ChatMessage[] | 是 | — | 对话消息列表，**不能为空**；最后一条通常是用户输入 |
| `model` | string | 否 | — | 期望使用的模型；不传 = 网关自动选择 |
| `stream` | boolean | 否 | `false` | 仅在 `/stream` 接口恒为流式（见备注） |
| `temperature` | number | 否 | — | 采样温度，范围 0 ~ 2 |
| `maxTokens` | number | 否 | — | 最大输出 token 数（正整数） |

### 1.3 `TokenUsage`

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `promptTokens` | number | 输入 token 数 |
| `completionTokens` | number | 输出 token 数 |
| `totalTokens` | number | 合计 |

### 1.4 `ChatResponse`（普通对话 / 流式 `done` 的统计字段）

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `requestId` | string | 本次请求编号，排查用 |
| `content` | string | 模型生成的正文（仅普通对话 `ChatResponse` 用；流式 `done` 不带 content） |
| `model` | string | 实际使用的模型 |
| `provider` | string | 实际服务提供方 |
| `usage` | TokenUsage | 用量（输入/输出/合计） |
| `fallbackUsed` | boolean | 是否发生了降级 |
| `attemptCount` | number | 已经尝试过几个提供方 |
| `latencyMs` | number | 端到端耗时（毫秒） |

## 2. 接口详情

### 2.1 普通对话

- **方法与路径**：`POST /api/v1/chat`
- **请求头**：`X-Api-Key`、`Content-Type: application/json`
- **请求体**：`ChatRequest`
- **请求示例**：

```json
{
  "messages": [
    { "role": "user", "content": "用一句话解释限流" }
  ],
  "model": "deepseek-chat",
  "temperature": 0.7,
  "maxTokens": 512
}
```

- **成功响应（HTTP 200）**：`ApiResponse<ChatResponse>`
- **失败响应**：

| 场景 | HTTP | code | message |
| --- | --- | --- | --- |
| 没带/带错/被禁用 X-Api-Key | 401 | 401 | （同公共约定） |
| `messages` 为空 / 参数类型错 | 400 | 400 | messages 不能为空 |
| 总额度不足 | 402 | 402 | 额度不足 |
| 每日预算用尽 | 402 | 402 | 今日预算已用完 |
| 触发限流 | 429 | 429 | 请求过于频繁，请稍后重试 |
| 所有模型提供方都失败 | 503 | 503 | 所有模型提供方均调用失败 |

- **备注**：普通对话一次性等全部生成完再返回；`attemptCount > 1` / `fallbackUsed=true` 表示中途换过提供方。

### 2.2 流式对话（SSE）

- **方法与路径**：`POST /api/v1/chat/stream`
- **请求头**：`X-Api-Key`、`Content-Type: application/json`、`Accept: text/event-stream`
- **请求体**：`ChatRequest`（与 2.1 相同；`stream` 字段可省略，本接口本身就是流式）
- **响应 Content-Type**：`text/event-stream`
- **SSE 事件格式**：每事件 `event: <名>\ndata: <JSON>\n\n`

| event | data | 说明 |
| --- | --- | --- |
| `delta` | `{"text": "限流就"}` | 一小段正文（**只放文本**，不含 token/时间——那时还不知道） |
| `done` | `{requestId, provider, model, fallbackUsed, attemptCount, latencyMs, promptTokens, completionTokens, totalTokens}` | 生成完成：带状态 + 总 token + 输入/输出 token；推完后服务端关闭连接 |
| `error` | `{"message": "...", "alreadyEmitted": false \| true}` | 出错：`alreadyEmitted` 表示“出错前是否已经吐过正文” |

**`done` 事件示例**：

```
event: done
data: {"requestId":"req-7f3a9c01d2e4b5a6","provider":"deepseek","model":"deepseek-chat","fallbackUsed":false,"attemptCount":1,"latencyMs":812,"promptTokens":120,"completionTokens":80,"totalTokens":200}
```

- **失败响应**：

| 场景 | 怎么返回 |
| --- | --- |
| 鉴权失败（401）/ 额度不足（402）/ 参数错（400）/ 限流（429） | **在流开始之前**：返回普通 JSON `ApiResponse`（HTTP 对应状态码），不是 SSE |
| 已经开始推流后出错（上游挂了 / 超时） | 在 SSE 里发 `error` 事件，然后关闭连接 |
| 已吐过内容（`alreadyEmitted=true`）后出错 | **不允许降级换模型**：发 `error` 事件后终止（见备注） |
| 还没吐过内容（`alreadyEmitted=false`）时出错 | 可以换下一个提供方重试（降级） |

- **备注（重要规则）**：
  1. **`delta` 只放文本**：生成中还不知道总 token 和耗时，这些在 `done` 里给。
  2. **已吐出内容后不能降级换模型**：备模型不知道主模型已经生成了哪些字，硬换会让用户看到上下文断裂的两段话 → 只能 `error` 终止。
  3. **客户端中断**：前端 `AbortController` 断开连接后，后端应停止继续向上游生成，并**留下记录**：写一条 `usage_log`（状态为客户端中断 / `CLIENT_ABORTED`，`success=false`；已经产生的 token 照实记）。
  4. 前端必须用 `fetch + ReadableStream` 读这条 SSE（`EventSource` 不能自定义请求头，带不了 `X-Api-Key`）。

### 2.3 获取可用模型列表

- **方法与路径**：`GET /api/v1/models`
- **用途**：调试台“模型选择”下拉框的选项来源
- **请求头**：`X-Api-Key`
- **请求参数**：无
- **成功响应（HTTP 200）**：`ApiResponse<ModelOption[]>`

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `name` | string | 模型标识（作为 `ChatRequest.model` 的值，如 `deepseek-chat`） |
| `provider` | string | 提供方名称（如 `deepseek`） |

```json
{
  "code": 0,
  "message": "ok",
  "data": [
    { "name": "deepseek-chat", "provider": "deepseek" },
    { "name": "deepseek-reasoner", "provider": "deepseek" }
  ]
}
```

- **失败响应**：

| 场景 | HTTP | code | message |
| --- | --- | --- | --- |
| 没带/带错/被禁用 X-Api-Key | 401 | 401 | （同公共约定） |
| 未捕获异常 | 500 | 500 | 服务器内部错误 |

- **备注**：下拉框第一项固定为“自动选择（不传 `model`）”，其后列出本接口返回的模型；接口失败时下拉可退化为手动输入 `model`。

## 3. 前端（调试台）展示规则

- **页面控件**：
  - API Key 输入框：首次输入后保存到 `localStorage`，之后自动带上；
  - 模型下拉框：选项来自 `GET /api/v1/models`；留空 = 自动选择（接口失败时可手动输入）；
  - 消息输入框 + 发送按钮 + 停止按钮；
  - 结果区：正文、`provider` / `model` / `usage` / `latencyMs` / `fallbackUsed` 提示。
- **发请求**：`messages: [{ role: "user", content: 输入框内容 }]`；模型选了就带 `model`。
- **流式渲染**：`fetch` 带 `X-Api-Key`；按 `\n\n` 切 SSE 事件，解析 `event:` / `data:` 行，`delta` 追加文本；收到 `done` 显示统计；收到 `error` 显示错误。
- **停止按钮**：`AbortController.abort()`；界面显示“已停止”，不再追加。
- **错误提示**：401 → “API Key 无效/被禁用”；402 → “额度不足”；429 → “被限流，稍后再试”；503 → “所有模型提供方均调用失败”；断线可提示重试。
- **降级提示**：`fallbackUsed=true` 时显示“本次发生降级”。

## 4. 缺口 / 待实现（后端）

| # | 事项 | 说明 |
| --- | --- | --- |
| 1 | 模型列表接口实现 | ✅ 已实现（2026-12-22）：`GET /api/v1/models` 返回 application.yaml 的 `chat.models`（mock 模型） |
| 2 | 客户端中断记录 | ✅ 已实现（2026-12-22）：发送失败 → `CLIENT_ABORTED` 写 `usage_log`（已产生的 token 照实记） |
| 3 | 流式 usage | 目前 Mock 用估算（字符数/2）；接真实上游时再开 `stream_options.include_usage` |
| 4 | 错误信息脱敏 | `error.message` 同 02-logs：只放摘要，不暴露原始异常/上游报文 |
| 5 | 降级/重试逻辑 | ✅ 已实现（2026-12-22）：Provider 降级链 + 熔断；未吐字前允许换 provider；`alreadyEmitted=true` 后只能终止 |
| 6 | 额度/限流检查 | ✅ 已实现（2026-12-22）：顺序 鉴权→校验→限流（Redis+Lua 令牌桶，按密钥分桶，capacity=20 / refill=5/s）→配额（usedTokens >= quotaTokens → 402）；流开始前返回普通 JSON；429 不带 Retry-After |

## 5. 决策记录

| # | 决策 | 理由 |
| --- | --- | --- |
| 1 | 调试台用 `X-Api-Key` 鉴权，页面输入并保存 `localStorage` | 与业务接口一致；管理员/开发者拿一把测试密钥来试 |
| 2 | 请求/响应沿用参考实现的 `ChatRequest` / `ChatResponse` 字段 | 已有学习基础；补全 `model` / `temperature` / `maxTokens` 可选参数 |
| 3 | SSE 事件只有三种：`delta` / `done` / `error` | `delta` 只放文本；`done` 带统计（总 token、输入输出 token、耗时、provider/model）；`error` 带 `alreadyEmitted` |
| 4 | 前端用 `fetch + ReadableStream` | `EventSource` 不能带 `X-Api-Key` 请求头 |
| 5 | 停止生成用 `AbortController`；后端记录 `CLIENT_ABORTED` | 用户主动停止也要留痕，且停止上游计费 |
| 6 | 已吐字后不降级 | 备模型不知道主模型已生成的内容，上下文断裂 |
| 7 | 流开始前的错误用 HTTP JSON 返回（401/402/400/429），流中错误用 `error` 事件 | 流开始前还没进入 SSE 协议 |
| 8 | 新增 `GET /api/v1/models` 提供模型下拉选项 | 已确认由后端提供（从 providers 配置汇总） |
| 9 | 请求体接受 `model` / `temperature` / `maxTokens` 可选字段 | 已确认全部采用 |
| 10 | 响应保留 `requestId` / `provider` / `usage` / `fallbackUsed` / `attemptCount` | 已确认全部保留 |
| 11 | 停止生成写入 `usage_log`（`CLIENT_ABORTED`） | 已确认应该记录 |
| 12 | 多厂商 Provider 适配：`ChatProvider` 接口 + `MockChatProvider` + `OpenAiCompatibleProvider` | 统一接口屏蔽厂商差异；换厂商改配置/加实现，业务层零改动 |
| 13 | 超时分层（由内向外递增）：connect-timeout-ms(3s) < timeout-ms(30/60s) < route.total-budget-ms(60s) | 内层快速失败，外层总预算兜住整条链 |
| 14 | 降级链 + 熔断（Redis 共享）：priority 升序、max-attempts；连续失败 3 次 → 熔断 30s → 半开只放 1 个探测 | 主模型挂了自动切轻量备用模型；恢复瞬间不被流量再次打挂 |
| 15 | 每日预算硬上限（按密钥、按 UTC 自然日，Redis `budget:key:{id}:{yyyyMMdd}`） | 超过 → 402 今日预算已用完；防止异常死循环夜间刷爆预算 |
