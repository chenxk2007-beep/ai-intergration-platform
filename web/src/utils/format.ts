/** ISO 时间 → 本地可读时间 */
export function formatTime(iso: string | null | undefined): string {
  if (!iso) return '-'
  const d = new Date(iso)
  if (Number.isNaN(d.getTime())) return iso
  return d.toLocaleString()
}

/** 密钥打码：sk-xxxx****last4 */
export function maskKey(keyValue: string | null | undefined): string {
  if (!keyValue) return '-'
  if (keyValue.length <= 12) return keyValue
  return `${keyValue.slice(0, 7)}****${keyValue.slice(-4)}`
}

export const TASK_STATES = [
  'CREATED',
  'GENERATING',
  'REVIEWING',
  'RETRYING',
  'FINALIZING',
  'COMPLETED',
  'FAILED',
  'CANCELLED',
]

export const TASK_STATE_LABELS: Record<string, string> = {
  CREATED: '已创建',
  GENERATING: '生成中',
  REVIEWING: '审查中',
  RETRYING: '待重写',
  FINALIZING: '定稿中',
  COMPLETED: '已完成',
  FAILED: '已失败',
  CANCELLED: '已取消',
}

export type TagType = 'primary' | 'success' | 'info' | 'warning' | 'danger'

export function stateTagType(state: string): TagType {
  switch (state) {
    case 'COMPLETED':
      return 'success'
    case 'FAILED':
      return 'danger'
    case 'CANCELLED':
      return 'info'
    case 'RETRYING':
      return 'warning'
    case 'GENERATING':
    case 'REVIEWING':
    case 'FINALIZING':
      return 'primary'
    default:
      return 'info'
  }
}
