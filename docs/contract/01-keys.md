# 01 · 密钥管理（API Keys）

> 版本：v1.0（2026-12-21 已确认）
> 对应页面：密钥管理页（管理员）
> 路径前缀：`/api/v1/admin/keys`

## 0. 功能清单（页面视角）

| 动作 | 接口 | 说明 |
| --- | --- | --- |
| 查看列表 | `GET /api/v1/admin/keys` | 展示所有虚拟密钥及用量 |
| 新建密钥 | `POST /api/v1/admin/keys` | 生成 `sk-` 开头的虚拟密钥 |
| 启用 / 禁用 | `POST /api/v1/admin/keys/{id}/enabled` | 禁用后该密钥调业务接口 → 401 |
| 重置用量 | `POST /api/v1/admin/keys/{id}/reset` | `usedTokens` 清零（不可撤销，前端需二次确认） |
| ~~删除~~ | **不提供** | 用“禁用”代替：`usage_log` 外键指向 `api_key`，物理删除会破坏历史账单 |

## 1. 数据结构 `ApiKeyView`（四个接口共用）

| 字段 | 类型 | 说明 | 取值范围 / 备注 |
| --- | --- | --- | --- |
| `id` | number | 主键 | 操作接口用 |
| `keyValue` | string | 虚拟密钥明文 | `sk-` + 24 位十六进制；⚠ 列表展示规范见第 3 节 |
| `displayName` | string | 密钥名称 | 就是“名字”，后端无“描述”字段 |
| `enabled` | boolean | 是否启用 | `false` 时业务接口返回 401 “该 API Key 已被禁用” |
| `quotaTokens` | number | 总额度（token） | ≥ 0 |
| `usedTokens` | number | 已用 token | ≥ 0 |
| `remainingTokens` | number | 剩余额度 | `max(0, quotaTokens - usedTokens)` |
| `usageRatio` | number | 使用率 | 0 ~ 1；`min(1, usedTokens / quotaTokens)`；**`quotaTokens <= 0` 时返回 `1.0`** |
| `createdAt` | string | 创建时间 | ISO-8601 UTC |

> 说明：**没有** `description`（描述）、`expiredAt`（过期时间）字段——不要在前端发明字段。

## 2. 接口详情

### 2.1 获取密钥列表

- **方法与路径**：`GET /api/v1/admin/keys`
- **用途**：密钥管理页表格数据
- **鉴权**：需请求头 `X-Admin-Token`（管理员 Token，见 00-common.md）
- **请求参数**：无
- **请求示例**：

```bash
curl http://localhost:8080/api/v1/admin/keys
```

- **成功响应（HTTP 200）**：`ApiResponse<ApiKeyView[]>`

```json
{
  "code": 0,
  "message": "ok",
  "data": [
    {
      "id": 1,
      "keyValue": "sk-demo0000000000000000000001",
      "displayName": "演示密钥",
      "enabled": true,
      "quotaTokens": 1000000,
      "usedTokens": 394,
      "remainingTokens": 999606,
      "usageRatio": 0.000394,
      "createdAt": "2026-12-21T08:00:00Z"
    }
  ]
}
```

- **失败响应**：无业务失败；未捕获异常 → 500
- **备注**：返回全部密钥，**无分页、无筛选**（密钥数量少，暂不需要）

### 2.2 新建密钥

- **方法与路径**：`POST /api/v1/admin/keys`
- **用途**：新建一把虚拟密钥
- **鉴权**：需请求头 `X-Admin-Token`（管理员 Token，见 00-common.md）
- **请求参数（query）**：

| 参数名 | 位置 | 类型 | 必填 | 默认值 | 说明 / 约束 |
| --- | --- | --- | --- | --- | --- |
| `name` | query | string | 是 | — | 密钥名称；⚠ 约束：**非空且不能全是空白，长度 ≤ 64**（已实现校验 2026-12-22） |
| `quota` | query | number(long) | 否 | `1000000` | 总额度；⚠ 约束：**必须 > 0**（已实现校验 2026-12-22） |

- **请求示例**：

```bash
curl -X POST "http://localhost:8080/api/v1/admin/keys?name=运营系统&quota=500000"
```

- **成功响应（HTTP 200）**：`ApiResponse<ApiKeyView>`（`keyValue` 为完整明文）
- **失败响应**：

| 场景 | HTTP | code | message |
| --- | --- | --- | --- |
| 缺少 `name` 参数 | 400 | 400 | 参数缺失（Spring 默认） |
| `name` 为空串 / 纯空白 | 400 | 400 | 密钥名称不能为空（已实现） |
| `quota <= 0` | 400 | 400 | 额度必须大于 0（已实现） |

- **备注**：**新建成功响应里的 `keyValue` 是唯一一次完整展示该密钥的机会**（见第 3 节展示规则）——前端应弹窗提示用户立即复制保存。

### 2.3 启用 / 禁用

- **方法与路径**：`POST /api/v1/admin/keys/{id}/enabled`
- **用途**：启用或禁用某把密钥（“禁用”= 软删除；“恢复”= `enabled=true`，**没有单独的恢复接口**）
- **鉴权**：需请求头 `X-Admin-Token`（管理员 Token，见 00-common.md）
- **请求参数**：

| 参数名 | 位置 | 类型 | 必填 | 说明 / 约束 |
| --- | --- | --- | --- | --- |
| `id` | path | number | 是 | 密钥主键 |
| `enabled` | query | boolean | 是 | `true` = 启用，`false` = 禁用 |

- **请求示例**：

```bash
curl -X POST "http://localhost:8080/api/v1/admin/keys/1/enabled?enabled=false"
```

- **成功响应（HTTP 200）**：`ApiResponse<ApiKeyView>`
- **失败响应**：

| 场景 | HTTP | code | message |
| --- | --- | --- | --- |
| 密钥不存在 | 404 | 404 | 密钥不存在：{id} |
| 缺少 `enabled` 或类型错误 | 400 | 400 | 参数缺失/类型错误（Spring 默认） |

- **备注**：`enabled=false` 后，业务接口用这把 key 调用会得到 **401** “该 API Key 已被禁用”。

### 2.4 重置用量

- **方法与路径**：`POST /api/v1/admin/keys/{id}/reset`
- **用途**：把 `usedTokens` 清零（相当于“重新开始算”）
- **鉴权**：需请求头 `X-Admin-Token`（管理员 Token，见 00-common.md）
- **请求参数**：

| 参数名 | 位置 | 类型 | 必填 | 说明 / 约束 |
| --- | --- | --- | --- | --- |
| `id` | path | number | 是 | 密钥主键 |

- **请求示例**：

```bash
curl -X POST "http://localhost:8080/api/v1/admin/keys/1/reset"
```

- **成功响应（HTTP 200）**：`ApiResponse<ApiKeyView>`（`usedTokens` 变为 0，`remainingTokens` 恢复为 `quotaTokens`）
- **失败响应**：

| 场景 | HTTP | code | message |
| --- | --- | --- | --- |
| 密钥不存在 | 404 | 404 | 密钥不存在：{id} |

- **备注**：**不可撤销**——前端点击前必须二次确认（“确认把已用额度清零？”）。

## 3. 前端展示规则（设计决策）

### 3.1 密钥明文显示

- **列表**：`keyValue` 打码显示（保留前缀 + 前几位，如 `sk-7629****`），不展示完整值。
- **新建成功后**：用弹窗/对话框展示完整 `keyValue` + 复制按钮 + 提示：“请立即保存，关闭后列表只显示打码”。
- **列表不提供“查看完整密钥”**：后端列表接口返回完整明文，“打码”只是 UI 行为，F12 可见（⚠ 真脱敏需后端配合，见缺口）。
- 已确认：按“**新建响应展示一次完整密钥 + 列表始终打码**”的 UI 约定执行。后端目前没有“0 可看 / ≥1 不可看”的字段；如果将来要做，字段方案见缺口 #7。

### 3.2 用量条（usageRatio）

- 进度条宽度 = `usageRatio × 100%`，另用 `1 - usageRatio` 画剩余部分。
- 配色（已确认）：**可用部分（剩余）= 绿，已用部分 = 灰**（绿代表“还能用”，与最初想法相反）。
- 两个边界值要单独处理并写注释：
  - `usageRatio === 0`：未使用，整条灰色（宽度 0%）
  - `usageRatio === 1`：已用完，整条满（宽度 100%）
  - 另：`quotaTokens <= 0` 时后端返回 `usageRatio = 1.0` → 页面显示“额度已用完”，**不是“无限”**。

### 3.3 状态标签（页面区分“能不能用”）

| 条件 | 标签 | 调业务接口时 |
| --- | --- | --- |
| `enabled === false` | 已禁用 | 401 “该 API Key 已被禁用” |
| `enabled === true && remainingTokens <= 0` | 额度已用完 | 402 额度不足 |
| 其它 | 正常 | 正常 |

### 3.4 按钮与确认

- 没有“删除”按钮；提供“禁用/启用”开关 + “重置用量”按钮。
- “禁用”“重置用量”都要弹二次确认。
- 新建成功后刷新列表。

## 4. 缺口 / 待实现（后端）

| # | 事项 | 说明 |
| --- | --- | --- |
| 1 | `name` 非空校验 | ✅ 已实现（2026-12-22）：空串 / 纯空白 / 超 64 字符 → 400 |
| 2 | `quota > 0` 校验 | ✅ 已实现（2026-12-22）：负数 / 0 → 400 |
| 3 | 管理员鉴权 | ✅ 已实现（2026-12-22）：X-Admin-Token 静态 Token（见 00-common.md） |
| 4 | 列表脱敏 / 查看完整密钥接口 | 列表接口返回完整 `keyValue`；建议改为打码，另提供受鉴权保护的查完整接口 |
| 5 | 长期未用清理 | “90 天未用 → 禁用/归档”。注意：**虚拟密钥是网关自己的数据**，厂商那边只有网关配置的那一把真密钥——不存在“从厂商删除虚拟密钥” |
| 6 | 操作审计（可选） | 记录谁禁用/重置了密钥 |
| 7 | “查看过几次”字段（可选） | 若要做“0 可看 / ≥1 不可看”，需要后端存一个状态字段 |

## 5. 决策记录

| # | 决策 | 理由 |
| --- | --- | --- |
| 1 | 不做删除，用禁用代替 | `usage_log.api_key_id` 外键指向 `api_key`，物理删除会破坏历史账单/对账 |
| 2 | 启用/禁用共用一个接口（`enabled` 布尔），不设独立“恢复”接口 | `enabled=true` 即恢复 |
| 3 | 完整密钥只在新建响应里展示一次，列表打码 | 防止旁人看到；前端提示用户立即保存 |
| 4 | `usageRatio` 取 0~1；`quotaTokens<=0` 时视为 1.0（已用完） | 与参考实现的计算一致 |
| 5 | “已禁用”（401）与“额度已用完”（402）分开成两个状态标签 | 两种“不能用”的原因和处理方式不同 |
| 6 | 接口前缀 `/api/v1/admin/keys` | 已确认使用 `/v1` 版本前缀；前端与后端同仓库（`web/` 目录） |
| 7 | 用量条配色：可用 = 绿、已用 = 灰 | 经确认反转最初想法（绿 = 还能用） |
| 8 | 完整密钥只在新建响应展示一次 + 列表打码 | 已确认 UI 约定（真脱敏列为后端缺口 #4） |
