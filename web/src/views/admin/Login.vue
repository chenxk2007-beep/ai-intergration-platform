<script setup lang="ts">
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { adminListKeys } from '@/api/admin'
import { clearAdminToken, setAdminToken } from '@/api/token'

const router = useRouter()
const token = ref('')
const loading = ref(false)

async function login() {
  const value = token.value.trim()
  if (!value) {
    ElMessage.warning('请输入管理员 Token')
    return
  }
  loading.value = true
  try {
    setAdminToken(value)
    // 验证：带 X-Admin-Token 调一个管理接口（200 = 凭证有效；401 会被拦截器清凭证并提示）
    await adminListKeys()
    ElMessage.success('验证通过')
    await router.push('/admin/keys')
  } catch {
    clearAdminToken()
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <div class="login-page">
    <el-card class="login-card">
      <h2>管理员登录</h2>
      <p class="hint">
        管理接口需要请求头 <code>X-Admin-Token</code>（开发环境默认：<code>admin-dev-token</code>）
      </p>
      <el-input v-model="token" placeholder="请输入管理员 Token" @keyup.enter="login" />
      <el-button type="primary" :loading="loading" class="submit" @click="login">验证并进入管理台</el-button>
      <p class="switch">我是业务方，<router-link to="/play/login">去业务方登录</router-link></p>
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
