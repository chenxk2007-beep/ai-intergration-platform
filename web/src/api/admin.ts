import { adminHttp } from './http'
import type {
  ApiKeyView,
  PageResult,
  UsageLogView,
  TaskView,
  StateHistoryView,
  LogQuery,
  TaskQuery,
} from '@/types/api'

// ---------- 01-keys ----------
export async function adminListKeys(): Promise<ApiKeyView[]> {
  return (await adminHttp.get('/api/v1/admin/keys')) as unknown as ApiKeyView[]
}

export async function adminCreateKey(name: string, quota: number): Promise<ApiKeyView> {
  return (await adminHttp.post('/api/v1/admin/keys', null, { params: { name, quota } })) as unknown as ApiKeyView
}

export async function adminSetKeyEnabled(id: number, enabled: boolean): Promise<ApiKeyView> {
  return (await adminHttp.post(`/api/v1/admin/keys/${id}/enabled`, null, { params: { enabled } })) as unknown as ApiKeyView
}

export async function adminResetKey(id: number): Promise<ApiKeyView> {
  return (await adminHttp.post(`/api/v1/admin/keys/${id}/reset`)) as unknown as ApiKeyView
}

// ---------- 02-logs ----------
export async function adminListLogs(query: LogQuery): Promise<PageResult<UsageLogView>> {
  const params: Record<string, unknown> = { page: query.page, size: query.size }
  if (query.provider) params.provider = query.provider
  if (query.success !== undefined) params.success = query.success
  if (query.apiKeyId !== undefined && query.apiKeyId !== null) params.apiKeyId = query.apiKeyId
  if (query.startTime) params.startTime = query.startTime
  if (query.endTime) params.endTime = query.endTime
  return (await adminHttp.get('/api/v1/admin/logs', { params })) as unknown as PageResult<UsageLogView>
}

// ---------- 03-tasks（管理员） ----------
export async function adminListTasks(query: TaskQuery): Promise<PageResult<TaskView>> {
  const params: Record<string, unknown> = { page: query.page, size: query.size }
  if (query.state) params.state = query.state
  if (query.apiKeyId !== undefined && query.apiKeyId !== null) params.apiKeyId = query.apiKeyId
  return (await adminHttp.get('/api/v1/admin/tasks', { params })) as unknown as PageResult<TaskView>
}

export async function adminGetTask(taskId: string): Promise<TaskView> {
  return (await adminHttp.get(`/api/v1/admin/tasks/${taskId}`)) as unknown as TaskView
}

export async function adminGetTaskHistory(taskId: string): Promise<StateHistoryView[]> {
  return (await adminHttp.get(`/api/v1/admin/tasks/${taskId}/history`)) as unknown as StateHistoryView[]
}
