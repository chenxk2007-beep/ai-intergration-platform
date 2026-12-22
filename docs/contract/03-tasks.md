# 03 · 任务状态机（Tasks）

> 版本：v1.0（2026-12-21 已确认）
> 对应页面：任务页（任务列表、任务详情、状态流转历史）
> 路径前缀：`/api/v1/tasks`

## 0. 功能清单（页面视角）

| 动作 | 接口 | 说明 |
| --- | --- | --- |
| 提交任务 | `POST /api/v1/tasks` | 立刻返回 taskId，后台异步执行 |
| 分页查询任务列表 | `GET /api/v1/tasks?page=&size=` | 返回 `{list, total}` |
| 查询单个任务 | `GET /api/v1/tasks/{taskId}` | 任务详情（含草稿/定稿/错误等） |
| 查看状态流转历史 | `GET /api/v1/tasks/{taskId}/history` | 一次任务的全过程轨迹 |
| 订阅任务状态变化（SSE） | `GET /api/v1/tasks/{taskId}/events` | 状态变化实时推送；终态时服务端关闭连接 |
| 取消任务 | `POST /api/v1/tasks/{taskId}/cancel` | 只有未结束的任务可以取消 |

> 6 个接口 = 提交 POST、列表 GET、详情 GET、历史 GET、SSE GET、取消 POST（与你的“post,get,get,get,get,post”对应；其中 SSE 接口是新增）。

## 1. 状态机

### 1.1 状态枚举（8 个，3 个终态）

| state | 中文（stateLabel） | 是否终态 finished |
| --- | --- | --- |
| `CREATED` | 已创建 | false |
| `GENERATING` | 生成中 | false |
| `REVIEWING` | 审查中 | false |
| `RETRYING` | 待重写 | false |
| `FINALIZING` | 定稿中 | false |
| `COMPLETED` | 已完成 | **true** |
| `FAILED` | 已失败 | **true** |
| `CANCELLED` | 已取消 | **true** |

### 1.2 状态迁移表（沿用参考实现）

| 当前状态 | 事件 → 下一状态 |
| --- | --- |
| CREATED | START → GENERATING；CANCEL → CANCELLED |
| GENERATING | GENERATED → REVIEWING；FAIL → FAILED；CANCEL → CANCELLED |
| REVIEWING | REVIEW_PASS → FINALIZING；REVIEW_REJECT → RETRYING；FAIL → FAILED（**不可取消**） |
| RETRYING | RETRY → GENERATING；FAIL → FAILED；CANCEL → CANCELLED |
| FINALIZING | FINALIZE → COMPLETED；FAIL → FAILED（**不可取消**） |
| COMPLETED / FAILED / CANCELLED | **无出边**（终态不可逆） |

> 已确认：取消只允许在 CREATED / GENERATING / RETRYING 这三个状态；REVIEWING / FINALIZING **不可取消**（前端也不显示取消按钮）。

## 2. 数据结构

### 2.1 `TaskView`

| 字段 | 类型 | 说明 | 取值范围 / 备注 |
| --- | --- | --- | --- |
| `taskId` | string | 任务编号 | 例：`task-4db5f72afd454ef8` |
| `apiKeyId` | number | 任务所属密钥的 id（管理员视图用来显示“谁的任务”） | — |
| `goal` | string | 任务目标（**= 页面上显示的“任务名称/描述”**，无单独 name 字段） | 1 ~ 2000 字符 |
| `state` | string | 当前状态 | 8 个枚举值之一 |
| `stateLabel` | string | 状态中文名 | 如“生成中” |
| `finished` | boolean | 是否终态 | `true` = COMPLETED / FAILED / CANCELLED |
| `retryCount` | number | 已重写次数 | ≥ 0 |
| `maxRetry` | number | 最多重写次数 | **默认 3（上限 3）** |
| `draftContent` | string \| null | 初稿内容 | 未生成时为 `null` |
| `finalContent` | string \| null | 定稿内容 | 未完成时为 `null` |
| `lastError` | string \| null | 最近一次错误摘要 | ⚠ 同 logs：**只放脱敏摘要，不暴露原始异常** |
| `lastReviewComment` | string \| null | 最近一次审查意见 | — |
| `createdAt` | string | 创建时间 | ISO-8601 UTC |
| `updatedAt` | string | 最近更新时间 | ISO-8601 UTC；**“卡住”判断靠它** |

### 2.2 `StateHistoryView`（一条 = 一次状态变化）

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `id` | number | 自增主键 |
| `fromState` | string \| null | 从哪个状态来（首条为 `null`） |
| `toState` | string | 到哪个状态去 |
| `event` | string | 触发事件（START / GENERATED / REVIEW_PASS / …） |
| `detail` | string \| null | 说明（如审查意见） |
| `createdAt` | string | 时间（ISO-8601 UTC） |

### 2.3 `SubmitTaskRequest`（提交任务请求体）

| 字段 | 类型 | 必填 | 约束 |
| --- | --- | --- | --- |
| `goal` | string | 是 | 不能为空/纯空白；**长度 ≤ 2000 字符** |

## 3. 接口详情

> **鉴权**：以下 6 个接口**全部**需要请求头 `X-Api-Key: <虚拟密钥>`（已确认）。
> 普通用户（X-Api-Key）**只能查看/操作属于该密钥自己的任务**（越权 → 404，不泄漏存在性）。
> 管理员要看**全部密钥**的任务，走 `/api/v1/admin/tasks/**`（见 3.7）。

### 3.1 提交任务

- **方法与路径**：`POST /api/v1/tasks`
- **请求头**：`X-Api-Key`、`Content-Type: application/json`
- **请求体**：`SubmitTaskRequest` → `{"goal": "写一篇介绍新产品的推广文章"}`
- **成功响应（HTTP 200）**：`ApiResponse<TaskView>`（`state=CREATED`，**立刻返回，不等执行**）
- **失败响应**：

| 场景 | HTTP | code | message |
| --- | --- | --- | --- |
| 没带/带错/被禁用 X-Api-Key | 401 | 401 | （同公共约定） |
| `goal` 缺失/空/纯空白 | 400 | 400 | 任务目标不能为空 |
| `goal` 超过 2000 字符 | 400 | 400 | 任务目标不能超过 2000 字 |

### 3.2 分页查询任务列表

- **方法与路径**：`GET /api/v1/tasks`
- **请求头**：`X-Api-Key`
- **请求参数（query）**：

| 参数名 | 类型 | 必填 | 默认值 | 说明 / 约束 |
| --- | --- | --- | --- | --- |
| `page` | number | 否 | `1` | 页码，从 1 开始；`< 1` → 400 |
| `size` | number | 否 | `20` | 每页条数 `1 ~ 100` |
| `state` | string | 否 | — | 可选筛选（8 个枚举值之一，如只看 FAILED）；不传 = 全部；非枚举值 → 400 |

- **成功响应**：`ApiResponse<PageResult<TaskView>>` → `{ "list": [...], "total": 12 }`
- **排序**：`createdAt` 倒序（最新在前）
- **范围**：只返回**属于当前 X-Api-Key 的**任务（已确认）
- **失败**：401；`page/size` 非法 → 400

### 3.3 查询单个任务

- **方法与路径**：`GET /api/v1/tasks/{taskId}`
- **请求头**：`X-Api-Key`
- **请求参数**：path `taskId`（string）
- **成功响应**：`ApiResponse<TaskView>`
- **失败**：

| 场景 | HTTP | code | message |
| --- | --- | --- | --- |
| 任务不存在 | 404 | 404 | 任务不存在：{taskId} |
| 任务不属于当前密钥 | 404 | 404 | 任务不存在：{taskId}（不泄漏存在性） |

### 3.4 查看状态流转历史

- **方法与路径**：`GET /api/v1/tasks/{taskId}/history`
- **请求头**：`X-Api-Key`
- **成功响应**：`ApiResponse<StateHistoryView[]>`（按 `id` 升序，不分页——单任务历史条数很少）
- **失败**：404 任务不存在；401

### 3.5 订阅任务状态变化（SSE）

- **方法与路径**：`GET /api/v1/tasks/{taskId}/events`
- **请求头**：`X-Api-Key`、`Accept: text/event-stream`
- **响应 Content-Type**：`text/event-stream`
- **事件类型**：

| event | data | 说明 |
| --- | --- | --- |
| `state` | `TaskView` JSON | 状态变化时推送（连接建立时先推一次当前状态） |
| `heartbeat` | `{}` | 心跳，每 **10 秒**一次（已确认） |
| `done` | `TaskView` JSON | 任务进入终态，推送后**服务端关闭连接** |
| `error` | `{"message": "..."}` | 出错时推送并关闭 |

- **行为**：连接建立 → 立即推当前 `TaskView`；中间状态变化推 `state`；终态推 `done` 并关闭。
- **失败**：401；404 任务不存在。
- **备注**：因为 `EventSource` 不能自定义请求头（带不了 `X-Api-Key`），前端要用 `fetch + ReadableStream` 来读这条 SSE（你会学过的）。断线后前端可重新调用 `GET /api/v1/tasks/{taskId}` 兜底。

### 3.6 取消任务

- **方法与路径**：`POST /api/v1/tasks/{taskId}/cancel`
- **请求头**：`X-Api-Key`（无请求体）
- **成功响应**：`ApiResponse<TaskView>`（`state=CANCELLED`）
- **失败**：

| 场景 | HTTP | code | message |
| --- | --- | --- | --- |
| 任务不存在 | 404 | 404 | 任务不存在：{taskId} |
| 任务已终态（COMPLETED / FAILED / CANCELLED） | **409** | 409 | 任务已结束，无法取消 |
| REVIEWING / FINALIZING 状态取消（不可取消） | 409 | 409 | 当前状态无法取消 |

### 3.7 管理端任务接口（管理员查看全部任务）⚠ 新增

> 业务接口 `/api/v1/tasks/**` 只能看**本密钥**的任务（越权 → 404）。
> 管理员要看**所有密钥**的任务，走 `/api/v1/admin/tasks/**`（管理接口，需请求头 `X-Admin-Token`，见 00-common.md）。

#### 3.7.1 管理员分页查询全部任务

- **方法与路径**：`GET /api/v1/admin/tasks`
- **请求参数（query）**：

| 参数名 | 类型 | 必填 | 默认值 | 说明 / 约束 |
| --- | --- | --- | --- | --- |
| `page` | number | 否 | `1` | 页码，从 1 开始；`< 1` → 400 |
| `size` | number | 否 | `20` | 每页条数 `1 ~ 100` |
| `state` | string | 否 | — | 8 个枚举值之一；非枚举 → 400 |
| `apiKeyId` | number | 否 | — | 按密钥筛选；不传 = 全部 |

- **成功响应**：`ApiResponse<PageResult<TaskView>>`；按 `createdAt` 倒序
- **失败**：`page/size/state` 非法 → 400

#### 3.7.2 管理员查看任意任务详情

- `GET /api/v1/admin/tasks/{taskId}` → `ApiResponse<TaskView>`；不存在 → 404

#### 3.7.3 管理员查看任意任务历史

- `GET /api/v1/admin/tasks/{taskId}/history` → `ApiResponse<StateHistoryView[]>`；不存在 → 404

## 4. 前端展示规则

- **列表列**：taskId（短显示）、goal（截断）、state 状态标签、retryCount / maxRetry、updatedAt、操作（查看/取消）。
- **管理员视图 vs 普通用户**：管理员任务页调 `/api/v1/admin/tasks`（全部密钥的任务，多显示 `apiKeyId` 列，可按 `state`/`apiKeyId` 筛选）；普通用户任务页调 `/api/v1/tasks`（只看自己的任务）。
- **任务详情**：状态进度、草稿 `draftContent`、定稿 `finalContent`、`lastError`、`lastReviewComment`、时间；下方是 `history` 时间线（`fromState → toState`、`event`、`detail`、`createdAt`）。
- **终态任务保留在列表中**：任务完成/失败/取消后**不会从列表消失**（否则用户看不到结果）；列表里它只是状态标签变了。
- **“卡住”提示**：任务处于非终态、且 `updatedAt` 距今 **超过 30 分钟**没有更新 → 显示“可能卡住”警告徽标（⚠ 提醒用户可取消/重试）。
- **取消按钮**：只有非终态任务显示；点击后二次确认。
- **SSE**：提交任务后 / 进入详情页时建立 SSE；页面离开时 `AbortController` 断开；连接断了回退到重新 GET 详情。

## 5. 缺口 / 待实现（后端）

| # | 事项 | 说明 |
| --- | --- | --- |
| 1 | `/api/v1/admin/**` 管理员鉴权 | ✅ 已实现（2026-12-22）：X-Admin-Token 静态 Token |
| 2 | 任务归属校验 | ✅ 已实现（2026-12-22）：越权查/订阅 → 404 |
| 3 | SSE 实现 | ✅ 已实现（2026-12-22）：`SseEmitter`（30min 超时）、10s 心跳、终态推 done 后关闭 |
| 4 | 僵尸任务回收 + 断点续跑 | ✅ 已实现（2026-12-22）：步骤表 `ai_task_step`；心跳租约 `lease_until`（6s，每 2s 续租）；租约过期 → claimLease CAS 重新调度续跑（跳过已 SUCCEEDED 步骤） |
| 5 | `lastError` 脱敏 | 同 02-logs 的 `errorMessage`：只放摘要，不暴露原始异常 |
| 6 | 状态迁移表 | 已确认：REVIEWING / FINALIZING 不可取消 |

## 6. 决策记录

| # | 决策 | 理由 |
| --- | --- | --- |
| 1 | 沿用 8 个状态 + 3 个终态 | 与参考实现一致；“未开始/执行中/已结束”太粗，看不出审查、重写等过程 |
| 2 | 6 个业务任务接口全部要求 `X-Api-Key`，且只能访问本密钥的任务（越权 → 404）；管理员看全部走 `/api/v1/admin/tasks/**` | 已确认：“区分普通用户只能看自己的，管理员看全部” |
| 3 | 任务列表分页 `{list, total}`，`createdAt` 倒序 | 与 02-logs 一致 |
| 4 | 提交请求体 `{goal}`，`goal` 必填、≤2000 字符 | 任务目标就是任务描述（无单独 name 字段） |
| 5 | 状态变化用 SSE 推送（10s 心跳），终态推 `done` 后关闭 | 你选 SSE；EventSource 带不了 header → 前端用 fetch+ReadableStream |
| 6 | 已结束的任务**保留**在列表 | 终态任务不能删，否则看不到结果 |
| 7 | 取消已终态任务 → 409；任务不存在 → 404 | 不是 400：409=状态冲突，404=不存在 |
| 8 | 非终态且 30 分钟未更新 → 前端显示“可能卡住”提示 | 你提的场景 |
| 9 | 任务列表支持 `state` 筛选（8 个枚举之一） | 已确认；管理员列表另支持 `apiKeyId` |
| 10 | 取消仅允许 CREATED / GENERATING / RETRYING 三个状态；REVIEWING / FINALIZING 及终态取消 → 409 | 已确认 |
| 11 | 管理员任务接口 `/api/v1/admin/tasks/**` | 已确认：管理员看全部任务，普通用户只能看自己的 |
| 12 | `TaskView` 增加 `apiKeyId` 字段 | 管理员视图要显示“谁的任务” |
| 13 | `maxRetry` 默认 3（上限 3） | 已确认：最大重试次数不能超过 3 次 |
| 14 | 两级状态机：任务级（8 状态）+ 步骤级 `ai_task_step`（generate / review / finalize） | 每步状态与文本产物实时落库 |
| 15 | 断点续跑：已 SUCCEEDED 的步骤直接读 output 跳过；重写时重置 generate/review 为 PENDING | 进程重启后不重算已完成的调用（省重跑成本） |
| 16 | 心跳租约 + CAS 抢占：`lease_until` 6s、心跳 2s；过期任务 `claimLease`（WHERE 租约过期）只有一个实例抢到 | 杜绝并发双跑；僵尸任务自动接管续跑 |
