import { createRouter, createWebHistory, type RouteRecordRaw } from 'vue-router'
import { adminListKeys } from '@/api/admin'
import { bizListModels } from '@/api/biz'
import { clearAdminToken, clearBizKey, getAdminToken, getBizKey } from '@/api/token'

const routes: RouteRecordRaw[] = [
  { path: '/', redirect: '/admin/login' },
  { path: '/admin/login', name: 'AdminLogin', component: () => import('@/views/admin/Login.vue') },
  {
    path: '/admin',
    component: () => import('@/layouts/AdminLayout.vue'),
    redirect: '/admin/keys',
    children: [
      { path: 'keys', name: 'AdminKeys', component: () => import('@/views/admin/Keys.vue') },
      { path: 'logs', name: 'AdminLogs', component: () => import('@/views/admin/Logs.vue') },
      { path: 'tasks', name: 'AdminTasks', component: () => import('@/views/admin/Tasks.vue') },
    ],
  },
  { path: '/play/login', name: 'PlayLogin', component: () => import('@/views/play/Login.vue') },
  {
    path: '/play',
    component: () => import('@/layouts/PlayLayout.vue'),
    redirect: '/play/chat',
    children: [
      { path: 'chat', name: 'PlayChat', component: () => import('@/views/play/Chat.vue') },
      { path: 'tasks', name: 'PlayTasks', component: () => import('@/views/play/Tasks.vue') },
    ],
  },
  { path: '/:pathMatch(.*)*', redirect: '/admin/login' },
]

const router = createRouter({
  history: createWebHistory(),
  routes,
})

/**
 * 两个路由守卫：
 *   管理员端 /admin/**  → 每次进入都调 adminListKeys() 验证 X-Admin-Token（401 → 清凭证回登录）
 *   业务端   /play/**   → 每次进入都调 bizListModels() 验证 X-Api-Key
 */
router.beforeEach(async (to) => {
  if (to.path === '/admin/login' || to.path === '/play/login') {
    return true
  }
  if (to.path.startsWith('/admin')) {
    if (!getAdminToken()) return '/admin/login'
    try {
      await adminListKeys()
      return true
    } catch {
      clearAdminToken()
      return '/admin/login'
    }
  }
  if (to.path.startsWith('/play')) {
    if (!getBizKey()) return '/play/login'
    try {
      await bizListModels()
      return true
    } catch {
      clearBizKey()
      return '/play/login'
    }
  }
  return true
})

export default router
