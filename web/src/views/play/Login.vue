<script setup lang="ts">
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { bizListModels } from '@/api/biz'
import { clearBizKey, setBizKey } from '@/api/token'

const router = useRouter()
const apiKey = ref('')
const loading = ref(false)

// 演示密钥：docs/db/schema.sql 里的种子密钥，仅用于本地演示，方便一键填入登录框
const DEMO_KEY = 'sk-4db5f72afd454ef8a1b2c3d4'

function fillDemoKey() {
  apiKey.value = DEMO_KEY
}

async function login() {
  const value = apiKey.value.trim()
  if (!value) {
    ElMessage.warning('请输入 API Key')
    return
  }
  loading.value = true
  try {
    setBizKey(value)
    // 验证：带 X-Api-Key 调 GET /api/v1/models（200 = 有效；401 会被拦截器清凭证并提示）
    await bizListModels()
    ElMessage.success('验证通过')
    await router.push('/play/chat')
  } catch {
    clearBizKey()
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <div class="login-page">
    <el-card class="login-card">
      <h2>业务方登录</h2>
      <p class="hint">
        业务接口需要请求头 <code>X-Api-Key</code>（虚拟密钥，格式 <code>sk-...</code>，由管理员在密钥管理页创建）<br />
        演示密钥（种子数据）：<code>sk-4db5f72afd454ef8a1b2c3d4</code>
        <el-button link type="primary" size="small" @click="fillDemoKey">一键填入</el-button>
      </p>
      <el-input v-model="apiKey" placeholder="请输入虚拟密钥 sk-..." @keyup.enter="login" />
      <el-button type="primary" :loading="loading" class="submit" @click="login">验证并进入调试台</el-button>
      <p class="switch">我是管理员，<router-link to="/admin/login">去管理员登录</router-link></p>
    </el-card>
  </div>
</template>

<style scoped>
.login-page {
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
}
.login-card {
  width: 420px;
}
h2 {
  margin: 0 0 8px;
  font-size: 20px;
}
.hint {
  color: #6b7280;
  font-size: 13px;
  line-height: 1.6;
  margin: 0 0 16px;
}
.submit {
  width: 100%;
  margin-top: 16px;
}
.switch {
  margin: 14px 0 0;
  font-size: 13px;
  color: #6b7280;
}
</style>
