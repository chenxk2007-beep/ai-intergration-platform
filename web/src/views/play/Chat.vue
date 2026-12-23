<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { bizChat, bizChatStream, bizListModels } from '@/api/biz'
import { rawChat } from '@/api/demo'
import { getBizKey } from '@/api/token'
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

// ---------- 验收演示：多厂商适配 / 分布式限流 / 主备降级 ----------
type DemoBusy = '' | 'models' | 'rate' | 'fallback'

const demoBusy = ref<DemoBusy>('')
const demoError = ref('')

interface ModelDemoRow {
  requestModel: string
  status: number
  provider: string
  model: string
  tokens: string
  latency: string
  note: string
}
const modelDemoRows = ref<ModelDemoRow[]>([])

interface RateDemoResult {
  total: number
  ok: number
  limited: number
  other: number
  message: string
}
const rateDemo = ref<RateDemoResult | null>(null)

interface FallbackDemoResult {
  status: number
  message: string
  provider?: string
  model?: string
  fallbackUsed?: boolean
  attemptCount?: number
  latencyMs?: number
  requestId?: string
}
const fallbackDemo = ref<FallbackDemoResult | null>(null)

async function refreshModels() {
  try {
    models.value = await bizListModels()
    ElMessage.success(`已刷新：${models.value.length} 个模型`)
  } catch {
    // 错误提示由拦截器统一处理
  }
}

/** 多模型切换演示：同一接口顺序调用全部已注册模型，展示统一出参（provider / model / tokens / 耗时） */
async function runModelSwitchDemo() {
  demoBusy.value = 'models'
  modelDemoRows.value = []
  demoError.value = ''
  try {
    if (!models.value.length) models.value = await bizListModels()
    const key = getBizKey()
    for (const m of models.value) {
      const r = await rawChat(key, {
        model: m.name,
        messages: [{ role: 'user', content: `多模型适配演示：请用一句话介绍 ${m.name}` }],
      })
      modelDemoRows.value.push({
        requestModel: m.name,
        status: r.status,
        provider: r.data?.provider ?? '-',
        model: r.data?.model ?? '-',
        tokens: r.data ? `${r.data.usage.promptTokens}/${r.data.usage.completionTokens}/${r.data.usage.totalTokens}` : '-',
        latency: r.data ? `${r.data.latencyMs}ms` : '-',
        note: r.status === 200 ? (r.data?.fallbackUsed ? '发生降级' : '正常') : r.message,
      })
    }
  } catch (e) {
    demoError.value = (e as Error).message || '演示失败'
  } finally {
    demoBusy.value = ''
  }
}

/** 限流演示：并发 25 次调用当前密钥 → 令牌桶装 20 个，其余 429（每秒补 5 个） */
async function runRateLimitDemo() {
  demoBusy.value = 'rate'
  rateDemo.value = null
  demoError.value = ''
  try {
    const key = getBizKey()
    const body: ChatRequest = { model: 'mock-fast', messages: [{ role: 'user', content: '限流演示' }] }
    const results = await Promise.all(Array.from({ length: 25 }, () => rawChat(key, body)))
    const ok = results.filter((r) => r.status === 200).length
    const limited = results.filter((r) => r.status === 429).length
    const first429 = results.find((r) => r.status === 429)
    rateDemo.value = {
      total: results.length,
      ok,
      limited,
      other: results.length - ok - limited,
      message: first429 ? first429.message : '本次未触发 429（令牌桶已补充或密钥被其它规则拦截）',
    }
  } catch (e) {
    demoError.value = (e as Error).message || '演示失败'
  } finally {
    demoBusy.value = ''
  }
}

/** 降级演示：model=mock-fail → 主提供方 mock 抛可重试异常 → 自动切备用 mock-backup（mock-lite） */
async function runFallbackDemo() {
  demoBusy.value = 'fallback'
  fallbackDemo.value = null
  demoError.value = ''
  try {
    const r = await rawChat(getBizKey(), {
      model: 'mock-fail',
      messages: [{ role: 'user', content: '降级演示：主模型失败自动切备用' }],
    })
    fallbackDemo.value = {
      status: r.status,
      message: r.message,
      provider: r.data?.provider,
      model: r.data?.model,
      fallbackUsed: r.data?.fallbackUsed,
      attemptCount: r.data?.attemptCount,
      latencyMs: r.data?.latencyMs,
      requestId: r.data?.requestId,
    }
  } catch (e) {
    demoError.value = (e as Error).message || '演示失败'
  } finally {
    demoBusy.value = ''
  }
}
</script>

<template>
  <div>
    <el-card class="demo-card">
      <div class="demo-head">
        <div>
          <span class="demo-title">能力验收演示 · 多厂商适配 / 分布式限流 / 主备降级</span>
          <span class="demo-sub">用当前登录的业务密钥真实调用接口，结果直接展示在下方（也会写入调用日志）</span>
        </div>
      </div>
      <div class="demo-actions">
        <el-button
          type="primary"
          plain
          :loading="demoBusy === 'models'"
          :disabled="!!demoBusy"
          @click="runModelSwitchDemo"
        >
          多模型切换演示（逐个调用已注册模型）
        </el-button>
        <el-button
          type="warning"
          plain
          :loading="demoBusy === 'rate'"
          :disabled="!!demoBusy"
          @click="runRateLimitDemo"
        >
          限流演示（并发 25 次 → 触发 429）
        </el-button>
        <el-button
          type="danger"
          plain
          :loading="demoBusy === 'fallback'"
          :disabled="!!demoBusy"
          @click="runFallbackDemo"
        >
          降级演示（mock-fail → 自动切备用）
        </el-button>
        <el-button @click="refreshModels">刷新模型列表</el-button>
      </div>

      <el-alert v-if="demoError" type="error" :closable="false" :title="demoError" style="margin-top: 10px" />

      <div v-if="modelDemoRows.length" class="demo-block">
        <div class="demo-block-title">
          多厂商模型统一适配：业务只传 model，同一接口按配置路由到不同提供方（ChatProvider 抽象 + 注册表 + 分层超时）
        </div>
        <el-table :data="modelDemoRows" size="small" border>
          <el-table-column prop="requestModel" label="请求 model" width="130" />
          <el-table-column label="HTTP" width="70">
            <template #default="{ row }">{{ row.status }}</template>
          </el-table-column>
          <el-table-column prop="provider" label="实际 provider" width="120" />
          <el-table-column prop="model" label="实际 model" width="120" />
          <el-table-column prop="tokens" label="token 入/出/总" min-width="130" />
          <el-table-column prop="latency" label="耗时" width="80" />
          <el-table-column prop="note" label="说明" min-width="120" />
        </el-table>
      </div>

      <div v-if="rateDemo" class="demo-block">
        <div class="demo-block-title">
          分布式令牌桶限流（Redis + Lua 原子执行，按密钥分桶：桶容量 20 允许突发，每秒补充 5 个令牌）
        </div>
        <el-alert
          type="info"
          :closable="false"
          :title="`并发 ${rateDemo.total} 次请求：成功 ${rateDemo.ok} 次（HTTP 200），被限流 ${rateDemo.limited} 次（HTTP 429），其它 ${rateDemo.other} 次`"
        />
        <div class="demo-sub" style="margin-top: 6px">
          被限流响应：{{ rateDemo.message }}（每个成功请求都记入调用日志并计入额度）
        </div>
      </div>

      <div v-if="fallbackDemo" class="demo-block">
        <div class="demo-block-title">
          主备模型熔断降级：model=mock-fail 让主提供方 mock 抛可重试异常 → 降级链自动切到备用 mock-backup（轻量模型 mock-lite）
        </div>
        <el-alert
          :type="fallbackDemo.status === 200 ? 'success' : 'error'"
          :closable="false"
          :title="
            fallbackDemo.status === 200
              ? `HTTP 200 · 实际提供方 ${fallbackDemo.provider} / ${fallbackDemo.model} · fallbackUsed=${fallbackDemo.fallbackUsed} · attemptCount=${fallbackDemo.attemptCount} · 耗时 ${fallbackDemo.latencyMs}ms · requestId=${fallbackDemo.requestId}`
              : `HTTP ${fallbackDemo.status} ${fallbackDemo.message}`
          "
        />
        <div v-if="fallbackDemo.status === 200 && fallbackDemo.fallbackUsed" class="demo-sub" style="margin-top: 6px">
          主提供方失败后自动换下一个提供方，业务代码零改动；调用日志里该记录「降级」列为 是
        </div>
      </div>
    </el-card>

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
.demo-card {
  margin-bottom: 16px;
}
.demo-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}
.demo-title {
  font-size: 15px;
  font-weight: 600;
}
.demo-sub {
  color: #6b7280;
  font-size: 12.5px;
  margin-left: 8px;
}
.demo-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 10px;
}
.demo-block {
  margin-top: 12px;
}
.demo-block-title {
  font-size: 13px;
  font-weight: 600;
  color: #374151;
  margin-bottom: 6px;
}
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
