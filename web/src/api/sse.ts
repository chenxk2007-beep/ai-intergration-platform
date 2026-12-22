import type { SseEvent } from '@/types/api'

/**
 * 读 SSE 流（fetch + ReadableStream）：
 *   按 \n\n 切事件，解析 event: / data: 行；残余片段留到下一轮拼接（网络分片不按事件边界切）
 */
export async function readSse(resp: Response, onEvent: (ev: SseEvent) => void): Promise<void> {
  if (!resp.body) {
    throw new Error('响应没有可读的 body')
  }
  const reader = resp.body.getReader()
  const decoder = new TextDecoder('utf-8')
  let buffer = ''

  while (true) {
    const { value, done } = await reader.read()
    if (done) break
    buffer += decoder.decode(value, { stream: true })

    let idx: number
    while ((idx = buffer.indexOf('\n\n')) >= 0) {
      const block = buffer.slice(0, idx)
      buffer = buffer.slice(idx + 2)

      let event = 'message'
      const dataLines: string[] = []
      for (const rawLine of block.split('\n')) {
        const line = rawLine.replace(/\r$/, '')
        if (line.startsWith('event:')) {
          event = line.slice(6).trim()
        } else if (line.startsWith('data:')) {
          dataLines.push(line.slice(5).replace(/^ /, ''))
        }
      }
      if (dataLines.length > 0) {
        onEvent({ event, data: dataLines.join('\n') })
      }
    }
  }
}
