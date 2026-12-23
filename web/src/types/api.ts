// 与后端契约（docs/contract）对齐的类型定义

export interface ApiResponse<T> {
  code: number
  message: string
  data: T
}

export interface PageResult<T> {
  list: T[]
  total: number
}

// ---------- 01-keys ----------
export interface ApiKeyView {
  id: number
  keyValue: string
  displayName: string
  enabled: boolean
  quotaTokens: number
  usedTokens: number
  remainingTokens: number
  usageRatio: number
  createdAt: string
}

// ---------- 02-logs ----------
export interface UsageLogView {
  id: number
  requestId: string
  apiKeyId: number | null
  providerName: string
  model: string
  promptTokens: number
  completionTokens: number
  totalTokens: number
  latencyMs: number
  success: boolean
  fallbackUsed: boolean
  errorMessage: string | null
  createdAt: string
}

export interface LogQuery {
  page: number
  size: number
  provider?: string
  success?: boolean
  apiKeyId?: number | null
  startTime?: string
  endTime?: string
}

// ---------- 03-tasks ----------
export interface TaskView {
  taskId: string
  apiKeyId: number
  goal: string
  state: string
  stateLabel: string
  finished: boolean
  retryCount: number
  maxRetry: number
  draftContent: string | null
  finalContent: string | null
  lastError: string | null
  lastReviewComment: string | null
  createdAt: string
  updatedAt: string
}

export interface StateHistoryView {
  id: number
  fromState: string | null
  toState: string
  event: string
  detail: string | null
  createdAt: string
}

export interface TaskQuery {
  page: number
  size: number
  state?: string
  apiKeyId?: number | null
}

// ---------- 04-chat ----------
export interface ModelOption {
  name: string
  provider: string
}

export interface ChatMessage {
  role: string
  content: string
}

export interface ChatRequest {
  messages: ChatMessage[]
  model?: string
  stream?: boolean
  temperature?: number
  maxTokens?: number
}

export interface TokenUsage {
  promptTokens: number
  completionTokens: number
  totalTokens: number
}

export interface ChatResponse {
  requestId: string
  content: string
  model: string
  provider: string
  usage: TokenUsage
  fallbackUsed: boolean
  attemptCount: number
  latencyMs: number
}

export interface ChatDoneData {
  requestId: string
  provider: string
  model: string
  fallbackUsed: boolean
  attemptCount: number
  latencyMs: number
  promptTokens: number
  completionTokens: number
  totalTokens: number
}

// ---------- SSE ----------
export interface SseEvent {
  event: string
  data: string
}

// ---------- 验收演示（/api/v1/admin/demo/**，管理员） ----------
export interface TaskStepView {
  id: number
  seq: number
  stepName: string
  status: string
  attempt: number
  output: string | null
  error: string | null
  startedAt: string | null
  finishedAt: string | null
  updatedAt: string | null
}

export interface ProviderInfo {
  name: string
  type: string
  priority: number
  models: string[]
  enabled: boolean
  registered: boolean
  apiKeyConfigured: boolean
  baseUrl: string | null
  connectTimeoutMs: number
  timeoutMs: number
}

export interface CircuitStatus {
  provider: string
  state: string
  failures: number
  failureThreshold: number
  cooldownSeconds: number
  openRemainingSeconds: number
  error?: string
}

export interface RabbitStatus {
  enabled: boolean
  reachable: boolean
  exchange: string
  dispatchQueue: string
  dlx: string
  dlq: string
  dispatchMessages?: number
  dispatchConsumers?: number
  dlqMessages?: number
  error?: string
}

export interface DemoStatus {
  demoKeys: {
    main: ApiKeyView
    small: ApiKeyView
  }
  providers: ProviderInfo[]
  chat: {
    maxAttempts: number
    failureThreshold: number
    cooldownSeconds: number
    totalBudgetMs: number
    dailyBudgetTokens: number
  }
  rateLimit: {
    enabled: boolean
    capacity: number
    refillPerSecond: number
  }
  task: {
    leaseSeconds: number
    heartbeatIntervalMs: number
    recoveryScanIntervalMs: number
    maxRetry: number
    mqEnabled: boolean
  }
  circuits: CircuitStatus[]
  redisReachable: boolean
  mysqlReachable: boolean
  tables: Record<string, number>
  rabbit: RabbitStatus
}

export interface BudgetFillResult {
  apiKeyId: number
  redisKey: string
  used: number
  limit: number
  ttlSeconds: number
}

export interface BudgetResetResult {
  apiKeyId: number
  redisKey: string
  deleted: boolean
}
