// 凭证存 sessionStorage：同一标签页刷新仍在，关闭标签页即失效
const ADMIN_TOKEN_KEY = 'ai_admin_token'
const BIZ_API_KEY = 'ai_biz_api_key'

export function getAdminToken(): string {
  return sessionStorage.getItem(ADMIN_TOKEN_KEY) || ''
}

export function setAdminToken(token: string) {
  sessionStorage.setItem(ADMIN_TOKEN_KEY, token.trim())
}

export function clearAdminToken() {
  sessionStorage.removeItem(ADMIN_TOKEN_KEY)
}

export function getBizKey(): string {
  return sessionStorage.getItem(BIZ_API_KEY) || ''
}

export function setBizKey(key: string) {
  sessionStorage.setItem(BIZ_API_KEY, key.trim())
}

export function clearBizKey() {
  sessionStorage.removeItem(BIZ_API_KEY)
}
