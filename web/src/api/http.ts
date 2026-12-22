import axios, { type AxiosError, type AxiosInstance, type InternalAxiosRequestConfig } from 'axios'
import { ElMessage } from 'element-plus'
import type { ApiResponse } from '@/types/api'
import { clearAdminToken, clearBizKey, getAdminToken, getBizKey } from './token'

/** 跳登录页（避免在登录页重复跳） */
function redirectToLogin(path: string) {
  if (window.location.pathname !== path) {
    window.location.href = path
  }
}

/**
 * 统一请求封装工厂：
 *   kind = admin → 请求拦截器自动加 X-Admin-Token；401 清凭证跳 /admin/login
 *   kind = biz   → 请求拦截器自动加 X-Api-Key；   401 清凭证跳 /play/login
 * 响应拦截器：HTTP 200 时解包 {code, message, data}（code===0 返回 data）；
 * 其它状态统一 ElMessage 提示（402/429/503 给业务语义提示）。
 */
function createHttp(kind: 'admin' | 'biz'): AxiosInstance {
  const http = axios.create({ timeout: 30000 })

  http.interceptors.request.use((config: InternalAxiosRequestConfig) => {
    if (kind === 'admin') {
      config.headers['X-Admin-Token'] = getAdminToken()
    } else {
      config.headers['X-Api-Key'] = getBizKey()
    }
    return config
  })

  http.interceptors.response.use(
    (resp) => {
      const body = resp.data as ApiResponse<unknown>
      if (body && typeof body === 'object' && 'code' in body) {
        if (body.code === 0) {
          return body.data as never
        }
        ElMessage.error(body.message || '请求失败')
        return Promise.reject(new Error(body.message || '请求失败'))
      }
      return resp.data
    },
    (error: AxiosError<ApiResponse<unknown>>) => {
      const status = error.response?.status
      const message = error.response?.data?.message || error.message || '请求失败'
      if (status === 401) {
        if (kind === 'admin') {
          clearAdminToken()
          redirectToLogin('/admin/login')
        } else {
          clearBizKey()
          redirectToLogin('/play/login')
        }
        ElMessage.error(message || '凭证无效')
      } else if (status === 402) {
        ElMessage.error(message || '额度不足')
      } else if (status === 429) {
        ElMessage.error(message || '请求过于频繁，请稍后重试')
      } else if (status === 503) {
        ElMessage.error(message || '所有模型提供方均调用失败')
      } else {
        ElMessage.error(message)
      }
      return Promise.reject(error)
    }
  )

  return http
}

export const adminHttp = createHttp('admin')
export const bizHttp = createHttp('biz')
