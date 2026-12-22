<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { bizChat, bizChatStream, bizListModels } from '@/api/biz'
import type { ChatDoneData, ChatRequest, ModelOption } from '@/types/api'

const models = ref<ModelOption[]>([])
const model = ref('')
const prompt = ref('')
const streaming = ref(true)
const loading = ref(false)

const content = ref('')
const note = ref('')
const meta = ref<{
  requestId: string
  provider: string
  model: string
  fallbackUsed: boolean
  attemptCount: number
  latencyMs: number
  promptTokens?: number
  completionTokens?: number
  totalTokens?: number
} | null>(null)

let controller: AbortController | null = null

onMounted(async () => {
  try {
    models.value = await bizListModels()
  } catch {
    // 错误提示由拦截器统一处理
  }
})

function buildRequest(): ChatRequest {
  const req: ChatRequest = { messages: [{ role: 'user', content: prompt.value.trim() }] }
  if (model.value) {
    req.model = model.value
  }
  if (streaming.value) {
    req.stream = true
  }
  return req
}

async function send() {
  if (!prompt.value.trim()) {
    ElMessage.warning('请输入内容')
    return
  }
  if (loading.value) return

  loading.value = true
  content.value = ''
  meta.value = null
  note.value = ''
  const req = buildRequest()

  if (!streaming.value) {
    try {
      const res = await bizChat(req)
      content.value = res.content
      meta.value = {
        requestId: res.requestId,
        provider: res.provider,
        model: res.model,
        fallbackUsed: res.fallbackUsed,
        attemptCount: res.attemptCount,
        latencyMs: res.latencyMs,
        promptTokens: res.usage.promptTokens,
        completionTokens: res.usage.completionTokens,
        totalTokens: res.usage.totalTokens,
      }
    } catch {
      // 错误提示由拦截器统一处理
    } finally {
      loading.value = false
    }
    return
  }

  controller = new AbortController()
  try {
    await bizChatStream(
      req,
      {
        onDelta: (text) => {
          content.value += text
        },
        onDone: (d: ChatDoneData) => {
          meta.value = {
            requestId: d.requestId,
            provider: d.provider,
            model: d.model,
            fallbackUsed: d.fallbackUsed,
            attemptCount: d.attemptCount,
            latencyMs: d.latencyMs,
            promptTokens: d.promptTokens,
            completionTokens: d.completionTokens,
            totalTokens: d.totalTokens,
          }
        },
        onError: (message, alreadyEmitted) => {
          note.value = `出错：${message}${alreadyEmitted ? '（已输出部分内容，无法降级）' : ''}`
          ElMessage.error(message)
        },
      },
      controller.signal
    )
  } catch (e) {
    const err = e as Error
    if (err.name === 'AbortError') {
      note.value = '已停止生成'
    } else if (!note.value) {
      ElMessage.error(err.message || '请求失败')
    }
  } finally {
    loading.value = false
    controller = null
  }
}

function stop() {
  controller?.abort()
}
</script>

<template>
  <div>
    <el-card>
      <div class="row">
        <el-select v-model="model" clearable placeholder="自动选择模型（不传 model）" style="width: 300px">
          <el-option
            v-for="m in models"
            :key="m.name"
            :label="`${m.name}（${m.provider}）`"
            :value="m.name"
          />
        </el-select>
        <el-switch v-model="streaming" active-text="流式 SSE" inactive-text="普通对话" />
      </div>
      <el-input
        v-model="prompt"
        type="textarea"
        :rows="3"
        placeholder="输入你的问题…"
        style="margin-top: 12px"
      />
      <div class="row" style="margin-top: 12px">
        <el-button type="primary" :loading="loading" @click="send">发送</el-button>
        <el-button v-if="loading" type="danger" plain @click="stop">停止生成</el-button>
      </div>
    </el-card>

    <el-card style="margin-top: 16px">
      <template #header>回复</template>
      <div class="answer">{{ content || '（暂无内容）' }}</div>
      <div v-if="note" class="note">{{ note }}</div>
      <div v-if="meta" class="meta">
        <el-tag>provider: {{ meta.provider }}</el-tag>
        <el-tag type="info">model: {{ meta.model }}</el-tag>
        <el-tag v-if="meta.fallbackUsed" type="warning">发生降级 · 尝试 {{ meta.attemptCount }} 家</el-tag>
        <el-tag>tokens: {{ meta.totalTokens }}（入 {{ meta.promptTokens }} / 出 {{ meta.completionTokens }}）</el-tag>
        <el-tag>耗时 {{ meta.latencyMs }} ms</el-tag>
        <el-tag type="info">requestId: {{ meta.requestId }}</el-tag>
      </div>
    </el-card>
  </div>
</template>

<style scoped>
.row {
  display: flex;
  align-items: center;
  gap: 14px;
}
.answer {
  min-height: 80px;
  white-space: pre-wrap;
  line-height: 1.7;
  word-break: break-word;
}
.note {
  margin-top: 10px;
  color: #e6a23c;
  font-size: 13px;
}
.meta {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 14px;
}
</style>
