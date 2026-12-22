<script setup lang="ts">
import { useRoute, useRouter } from 'vue-router'
import { clearAdminToken } from '@/api/token'

const route = useRoute()
const router = useRouter()

function logout() {
  clearAdminToken()
  router.push('/admin/login')
}
</script>

<template>
  <el-container class="layout">
    <el-aside width="210px" class="aside">
      <div class="brand">AI 接入平台 · 管理台</div>
      <el-menu
        :default-active="route.path"
        router
        background-color="#0f1e33"
        text-color="#c0c4cc"
        active-text-color="#ffffff"
      >
        <el-menu-item index="/admin/keys">密钥管理</el-menu-item>
        <el-menu-item index="/admin/logs">调用日志</el-menu-item>
        <el-menu-item index="/admin/tasks">任务管理</el-menu-item>
      </el-menu>
    </el-aside>
    <el-container>
      <el-header class="header">
        <span class="who">管理员模式 · 每次进入页面都会验证 X-Admin-Token</span>
        <el-button size="small" @click="logout">退出登录</el-button>
      </el-header>
      <el-main class="main"><router-view /></el-main>
    </el-container>
  </el-container>
</template>

<style scoped>
.layout {
  height: 100vh;
}
.aside {
  background: #0f1e33;
}
.brand {
  color: #fff;
  font-weight: 600;
  padding: 18px 16px;
  font-size: 15px;
}
.aside :deep(.el-menu) {
  border-right: none;
}
.header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  background: #fff;
  border-bottom: 1px solid #e5e7eb;
}
.who {
  color: #6b7280;
  font-size: 13px;
}
.main {
  background: #f5f7fa;
}
</style>
