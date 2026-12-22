<script setup lang="ts">
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { clearBizKey, getBizKey } from '@/api/token'
import { maskKey } from '@/utils/format'

const route = useRoute()
const router = useRouter()
const maskedKey = computed(() => maskKey(getBizKey()))

function logout() {
  clearBizKey()
  router.push('/play/login')
}
</script>

<template>
  <el-container class="layout">
    <el-aside width="210px" class="aside">
      <div class="brand">AI 接入平台 · 业务方</div>
      <el-menu
        :default-active="route.path"
        router
        background-color="#113322"
        text-color="#c0c4cc"
        active-text-color="#ffffff"
      >
        <el-menu-item index="/play/chat">对话调试台</el-menu-item>
        <el-menu-item index="/play/tasks">我的任务</el-menu-item>
      </el-menu>
    </el-aside>
    <el-container>
      <el-header class="header">
        <span class="who">业务方模式 · 当前密钥 {{ maskedKey }}</span>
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
  background: #113322;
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
