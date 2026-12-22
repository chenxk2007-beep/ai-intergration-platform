import { bizHttp } from './http'
import { clearBizKey, getBizKey } from './token'
import { readSse } from './sse'
import type {
  ChatDoneData,
  ChatRequest,
  ChatResponse,
  ModelOption,
  PageResult,
  StateHistoryView,
  TaskView,
} from '@/types/api'

// ---------- 04-chat ----------
export async function bizListModels(): Promise<ModelOption[]> {
  return (await bizHttp.get('/api/v1/models')) as unknown as ModelOption[]
}

export async function bizChat(req: ChatRequest): Promise<ChatResponse> {
  return (await bizHttp.post('/api/v1/chat', req)) as unknown as ChatResponse
}

export interface ChatStreamHandlers {
  onDelta: (text: string) => void
  onDone: (data: ChatDoneData) => void
  onError: (message: string, alreadyEmitted?: boolean) => void
}

/** 流式对话：fetch + ReadableStream 读 SSE（EventSource 带不了 X-Api-Key） */
export async function bizChatStream(
  req: ChatRequest,
  handlers: ChatStreamHandlers,
  signal?: AbortSignal
): Promise<void> {
  const resp = await fetch('/api/v1/chat/stream', {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      Accept: 'text/event-stream',
      'X-Api-Key': getBizKey(),
    },
    body: JSON.stringify(req),
    signal,
  })

  if (!resp.ok) {
    if (resp.status === 401) {
      clearBizKey()
      window.location.href = '/play/login'
      return
    }
    let message = `请求失败（HTTP ${resp.status}）`
    try {
      const body = await resp.json()
      if (body && body.message) message = body.message
    } catch {
      // ignore
    }
    handlers.onError(message)
    return
  }

  await readSse(resp, (ev) => {
    let data: Record<string, never> | null = null
    try {
      data = JSON.parse(ev.data)
    } catch {
      return
    }
    if (ev.event === 'delta') {
      handlers.onDelta((data as { text?: string }).text ?? '')
    } else if (ev.event === 'done') {
      handlers.onDone(data as unknown as ChatDoneData)
    } else if (ev.event === 'error') {
      const d = data as { message?: string; alreadyEmitted?: boolean }
      handlers.onError(d.message ?? '生成出错', d.alreadyEmitted)
    }
  })
}

// ---------- 03-tasks（业务方，X-Api-Key） ----------
export async function bizSubmitTask(goal: string): Promise<TaskView> {
  return (await bizHttp.post('/api/v1/tasks', { goal })) as unknown as TaskView
}

export async function bizListTasks(page: number, size: number, state?: string): Promise<PageResult<TaskView>> {
  const params: Record<string, unknown> = { page, size }
  if (state) params.state = state
  return (await bizHttp.get('/api/v1/tasks', { params })) as unknown as PageResult<TaskView>
}

export async function bizGetTask(taskId: string): Promise<TaskView> {
  return (await bizHttp.get(`/api/v1/tasks/${taskId}`)) as unknown as TaskView
}

export async function bizGetTaskHistory(taskId: string): Promise<StateHistoryView[]> {
  return (await bizHttp.get(`/api/v1/tasks/${taskId}/history`)) as unknown as StateHistoryView[]
}

export async function bizCancelTask(taskId: string): Promise<TaskView> {
  return (await bizHttp.post(`/api/v1/tasks/${taskId}/cancel`)) as unknown as TaskView
}

export interface TaskStreamHandlers {
  onState: (task: TaskView) => void
  onDone: (task: TaskView) => void
  onError: (message: string) => void
}

/** 订阅任务状态变化（SSE：state / heartbeat / done / error） */
export async function bizSubscribeTaskEvents(
  taskId: string,
  handlers: TaskStreamHandlers,
  signal?: AbortSignal
): Promise<void> {
  const resp = await fetch(`/api/v1/tasks/${taskId}/events`, {
    headers: { Accept: 'text/event-stream', 'X-Api-Key': getBizKey() },
    signal,
  })
  if (!resp.ok) {
    if (resp.status === 401) {
      clearBizKey()
      window.location.href = '/play/login'
      return
    }
    handlers.onError(`订阅任务失败（HTTP ${resp.status}）`)
    return
  }
  await readSse(resp, (ev) => {
    if (ev.event === 'heartbeat') return
    let data: Record<string, unknown>
    try {
      data = JSON.parse(ev.data)
    } catch {
      return
    }
    if (ev.event === 'state') {
      handlers.onState(data as unknown as TaskView)
    } else if (ev.event === 'done') {
      handlers.onDone(data as unknown as TaskView)
    } else if (ev.event === 'error') {
      handlers.onError((data.message as string) ?? '任务出错')
    }
  })
}
