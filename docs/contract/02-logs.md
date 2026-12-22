# 02 · 调用日志（Usage Logs）

> 版本：v1.0（2026-12-21 已确认）
> 对应页面：调用日志页（管理员）
> 路径前缀：`/api/v1/admin/logs`

## 0. 功能清单（页面视角）

| 动作 | 接口 | 说明 |
| --- | --- | --- |
| 分页查询调用日志 | `GET /api/v1/admin/logs` | 支持分页 + 多条件筛选（provider / success / apiKeyId / 时间范围） |

## 1. 数据结构 `UsageLogView`（一行 = 一次模型调用）

| 字段 | 类型 | 说明 | 取值范围 / 备注 |
| --- | --- | --- | --- |
| `id` | number | 主键 | 用于稳定排序 |
| `requestId` | string | 一次用户请求的编号 | 同一次请求的重试/降级多行共用 |
| `apiKeyId` | number | 哪把密钥产生的这笔调用 | 对应密钥管理页的 `id` |
| `providerName` | string | 服务提供方 | 如 `mock` / `deepseek` |
| `model` | string | 模型名 | 如 `mock-fast`、`deepseek-chat` |
| `promptTokens` | number | 输入 token | ≥ 0 |
| `completionTokens` | number | 输出 token | ≥ 0 |
| `totalTokens` | number | 合计 token | = prompt + completion |
| `latencyMs` | number | 调用耗时（毫秒） | ≥ 0 |
| `success` | boolean | 本次调用是否成功 | `false` 时 `errorMessage` 有值 |
| `fallbackUsed` | boolean | 是否发生了降级 | — |
| `errorMessage` | string \| null | 失败原因（**脱敏摘要**，如“上游调用超时”） | 成功时为 `null`；⚠ 禁止返回原始异常栈 / 上游报文原文 / 内部 URL / 密钥等敏感信息（原始错误只写服务端日志） |
| `createdAt` | string | 调用时间 | ISO-8601 UTC |

## 2. 接口详情

### 2.1 分页查询日志

- **方法与路径**：`GET /api/v1/admin/logs`
- **用途**：调用日志页表格数据
- **鉴权**：需请求头 `X-Admin-Token`（管理员 Token，见 00-common.md）
- **请求参数（query）**：

| 参数名 | 位置 | 类型 | 必填 | 默认值 | 说明 / 约束 |
| --- | --- | --- | --- | --- | --- |
| `page` | query | number | 否 | `1` | 页码，从 1 开始；`< 1` → 400 |
| `size` | query | number | 否 | `20` | 每页条数，范围 `1 ~ 100`；超范围 → 400 |
| `provider` | query | string | 否 | — | 按 `providerName` 精确筛选；不传 = 全部 |
| `success` | query | boolean | 否 | — | `true` / `false`；不传 = 全部 |
| `apiKeyId` | query | number | 否 | — | 按密钥筛选；不传 = 全部 |
| `startTime` | query | string (ISO-8601) | 否 | — | 起始时间（含），如 `2026-12-21T08:00:00Z` |
| `endTime` | query | string (ISO-8601) | 否 | — | 截止时间（不含） |

> 说明：`apiKeyId` / `startTime` / `endTime` 为场景需要补充的筛选参数（已确认命名）。

- **请求示例**：

```bash
# 第 1 页，每页 20 条，provider=deepseek，只看失败，密钥 id=2，最近半小时
curl "http://localhost:8080/api/v1/admin/logs?page=1&size=20&provider=deepseek&success=false&apiKeyId=2&startTime=2026-12-21T08:00:00Z&endTime=2026-12-21T08:30:00Z"
```

- **成功响应（HTTP 200）**：`ApiResponse<PageResult<UsageLogView>>`

```json
{
  "code": 0,
  "message": "ok",
  "data": {
    "list": [
      {
        "id": 1024,
        "requestId": "req-7f3a9c01d2e4b5a6",
        "apiKeyId": 2,
        "providerName": "deepseek",
        "model": "deepseek-chat",
        "promptTokens": 120,
        "completionTokens": 80,
        "totalTokens": 200,
        "latencyMs": 812,
        "success": true,
        "fallbackUsed": false,
        "errorMessage": null,
        "createdAt": "2026-12-21T08:12:30Z"
      }
    ],
    "total": 37
  }
}
```

**`PageResult<T>` 结构**：

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `list` | T[] | 当前页数据 |
| `total` | number | 满足筛选条件的**总条数**（不是当前页条数），前端分页器用 |

- **失败响应**：

| 场景 | HTTP | code | message |
| --- | --- | --- | --- |
| `page < 1` | 400 | 400 | page 必须大于等于 1 |
| `size < 1` 或 `size > 100` | 400 | 400 | size 取值范围 1~100 |
| `success=abc`（非布尔） | 400 | 400 | 参数类型错误 |
| `startTime` / `endTime` 格式错误，或 `startTime > endTime` | 400 | 400 | 时间格式错误 / 起始时间不能晚于截止时间 |
| 未捕获异常 | 500 | 500 | 服务器内部错误 |

- **备注**：

1. **筛选无结果不是错误**：条件合法但一条都没查到 → 返回 **200** + `{ "list": [], "total": 0 }`，**不是 400/404**。
2. `apiKeyId` 填一个不存在的 id → 同样返回 200 空列表（不 404）。
3. `page` 超过最后一页 → 200 空列表，`total` 不变。
4. **排序**：`createdAt` 倒序（最新在前）；同一时刻按 `id` 倒序。
5. 所有筛选参数都可省略；全不传 = 查全部（分页）。
6. **`errorMessage` 脱敏**：只返回简短、对管理员友好的失败摘要（如“上游调用超时”“请求过于频繁”）；**禁止**返回原始异常堆栈、上游返回报文、内部地址、密钥等敏感信息。原始错误详情只记服务端日志。

## 3. 前端展示规则

- **表格列**：调用时间、requestId、密钥（apiKeyId，可映射为密钥名）、provider、model、token（输入/输出/合计）、耗时 ms、成功/失败、是否降级、错误信息（失败时 tooltip 展示）。
- **筛选栏**：provider（下拉）、success（全部/成功/失败）、apiKeyId（下拉，选项来自密钥列表）、时间范围（开始/结束）。
- 点“查询”时把 `page` 重置为 1；翻页保持筛选条件。
- 分页器显示 `total`；每页条数可选 10 / 20 / 50（不超过 100）。
- 空结果显示“暂无符合条件的调用日志”（空状态），不是报错。

## 4. 缺口 / 待实现（后端）

| # | 事项 | 说明 |
| --- | --- | --- |
| 1 | 分页 + 筛选的实现 | ✅ 已实现（2026-12-22）：GET /api/v1/admin/logs 已支持 page/size/provider/success/apiKeyId/startTime/endTime |
| 2 | 管理员鉴权 | ✅ 已实现（2026-12-22）：X-Admin-Token 静态 Token |
| 3 | 密钥名称 | 若前端要显示密钥名，可用 `/api/v1/admin/keys` 列表映射，或后端在日志里直接带 `apiKeyName`（可选） |
| 4 | 索引 | 数据库需为 `created_at`、`api_key_id`、`provider_name` 等筛选字段建索引（数据量大了才明显） |

## 5. 决策记录

| # | 决策 | 理由 |
| --- | --- | --- |
| 1 | 返回 `{list, total}` 而不是裸数组 | 前端分页器需要总数 |
| 2 | 筛选参数全部放 query | 简单直观，URL 可直接分享条件 |
| 3 | 筛选无结果返回 200 + 空列表 | “没查到”是正常结果，不是接口失败；只有参数非法才 400 |
| 4 | 补充 `apiKeyId` / `startTime` / `endTime` 筛选 | 场景需要（某把密钥的失败调用、最近半小时） |
| 5 | 列表默认按 `createdAt` 倒序 | 管理员最关心最新调用 |
| 6 | 分页默认 `page=1, size=20`，上限 100 | 防止一次拉太多 |
| 7 | `errorMessage` 只返回脱敏摘要，不暴露原始错误 | 防止泄漏内部异常栈 / 上游报文 / 敏感信息；原始错误只进服务端日志 |
| 8 | 接口只返回 `{list, total}`，不回显 page/size | 前端自己知道请求的 page/size，无需重复 |
