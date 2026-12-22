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
