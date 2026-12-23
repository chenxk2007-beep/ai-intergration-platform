import axios from 'axios'
import { getAdminToken } from './token'
import type {
  BudgetFillResult,
  BudgetResetResult,
  ChatRequest,
  ChatResponse,
  CircuitStatus,
  DemoStatus,
  TaskStepView,
  TaskView,
} from '@/types/api'

/**
 * 验收演示专用请求封装（挂在现有页面的「演示按钮」用）：
 *   - 普通页面用的 adminHttp / bizHttp 会把非 200 统一弹错并 reject，
 *     而验收演示需要把 200 / 402 / 429 / 401 等真实状态码当作「演示结果」展示出来；
 *   - 所以这里用裸 axios（validateStatus 放行所有状态码），由调用方拿到 status + message 自己渲染。
 */
const raw = axios.create({ timeout: 30000, validateStatus: () => true })

function adminHeaders(): Record<string, string> {
  return { 'X-Admin-Token': getAdminToken() }
}

async function adminCall<T>(method: 'get' | 'post', url: string): Promise<T> {
  const resp = method === 'get'
    ? await raw.get(url, { headers: adminHeaders() })
    : await raw.post(url, null, { headers: adminHeaders() })
  if (resp.status !== 200 || resp.data?.code !== 0) {
    throw new Error(resp.data?.message || `请求失败（HTTP ${resp.status}）`)
  }
  return resp.data.data as T
}

// ---------- 管理员验收辅助接口 ----------
export function demoGetStatus(): Promise<DemoStatus> {
  return adminCall<DemoStatus>('get', '/api/v1/admin/demo/status')
}

export function demoResetCircuit(): Promise<CircuitStatus[]> {
  return adminCall<CircuitStatus[]>('post', '/api/v1/admin/demo/circuit/reset')
}

export function demoFillBudget(): Promise<BudgetFillResult> {
  return adminCall<BudgetFillResult>('post', '/api/v1/admin/demo/budget/fill')
}

export function demoResetBudget(): Promise<BudgetResetResult> {
  return adminCall<BudgetResetResult>('post', '/api/v1/admin/demo/budget/reset')
}

export function demoGetTaskSteps(taskId: string): Promise<TaskStepView[]> {
  return adminCall<TaskStepView[]>('get', `/api/v1/admin/demo/tasks/${taskId}/steps`)
}

export function demoBreakpointTask(goal?: string): Promise<{ taskId: string; goal: string }> {
  const q = goal ? `?goal=${encodeURIComponent(goal)}` : ''
  return adminCall<{ taskId: string; goal: string }>('post', `/api/v1/admin/demo/tasks/breakpoint${q}`)
}

// ---------- 业务接口裸调用（不弹全局错误提示，返回真实 HTTP 状态码） ----------
export interface RawApiResult<T> {
  status: number
  message: string
  data: T | null
}

function unpack<T>(resp: { status: number; data?: { code?: number; message?: string; data?: T } }): RawApiResult<T> {
  const body = resp.data
  return {
    status: resp.status,
    message: body?.message ?? '',
    data: body?.data ?? null,
  }
}

/** 用指定虚拟密钥调一次普通对话（拿到真实状态码：200 / 402 / 429 / 503 ...） */
export async function rawChat(apiKey: string, body: ChatRequest): Promise<RawApiResult<ChatResponse>> {
  const resp = await raw.post('/api/v1/chat', body, {
    headers: { 'Content-Type': 'application/json', 'X-Api-Key': apiKey },
  })
  return unpack<ChatResponse>(resp)
}

/** 用指定虚拟密钥提交任务 */
export async function rawSubmitTask(apiKey: string, goal: string): Promise<RawApiResult<TaskView>> {
  const resp = await raw.post('/api/v1/tasks', { goal }, {
    headers: { 'Content-Type': 'application/json', 'X-Api-Key': apiKey },
  })
  return unpack<TaskView>(resp)
}

/** 用指定虚拟密钥取消任务 */
export async function rawCancelTask(apiKey: string, taskId: string): Promise<RawApiResult<TaskView>> {
  const resp = await raw.post(`/api/v1/tasks/${taskId}/cancel`, null, {
    headers: { 'X-Api-Key': apiKey },
  })
  return unpack<TaskView>(resp)
}
