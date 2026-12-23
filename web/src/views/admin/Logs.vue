<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { adminListKeys, adminListLogs } from '@/api/admin'
import { demoGetStatus, demoResetCircuit, rawChat } from '@/api/demo'
import type { ApiKeyView, ChatResponse, CircuitStatus, DemoStatus, UsageLogView } from '@/types/api'
import { formatTime } from '@/utils/format'

const loading = ref(false)
const rows = ref<UsageLogView[]>([])
const total = ref(0)
const page = ref(1)
const size = ref(20)

const filters = reactive({
  provider: '',
  success: '' as '' | 'true' | 'false',
  apiKeyId: undefined as number | undefined,
  startTime: '',
  endTime: '',
})

const keys = ref<ApiKeyView[]>([])

async function load() {
  loading.value = true
  try {
    const res = await adminListLogs({
      page: page.value,
      size: size.value,
      provider: filters.provider.trim() || undefined,
      success: filters.success === '' ? undefined : filters.success === 'true',
      apiKeyId: filters.apiKeyId,
      startTime: filters.startTime.trim() || undefined,
      endTime: filters.endTime.trim() || undefined,
    })
    rows.value = res.list
    total.value = res.total
  } finally {
    loading.value = false
  }
}

function search() {
  page.value = 1
  void load()
}

function resetFilters() {
  filters.provider = ''
  filters.success = ''
  filters.apiKeyId = undefined
  filters.startTime = ''
  filters.endTime = ''
  search()
}

function changePage(p: number) {
  page.value = p
  void load()
}

function changeSize(s: number) {
  size.value = s
  page.value = 1
  void load()
}

onMounted(async () => {
  try {
    keys.value = await adminListKeys()
  } catch {
    // 忽略：密钥下拉加载失败不影响日志页主体
  }
  await load()
  void refreshDemoStatus()
})

// ---------- 验收演示：主备降级 / 熔断 ----------
type DemoLineType = 'success' | 'warning' | 'error' | 'info'
interface DemoLine {
  text: string
  type: DemoLineType
}

const demoStatus = ref<DemoStatus | null>(null)
const circuits = ref<CircuitStatus[]>([])
const demoBusy = ref<'' | 'fallback' | 'circuit' | 'reset'>('')
const demoLines = ref<DemoLine[]>([])

async function refreshDemoStatus(): Promise<DemoStatus | null> {
  try {
    const s = await demoGetStatus()
    demoStatus.value = s
    circuits.value = s.circuits
    return s
  } catch {
    return null
  }
}

function pushLine(text: string, type: DemoLineType = 'info') {
  demoLines.value.push({ text, type })
}

function describeCall(label: string, status: number, message: string, data: ChatResponse | null): string {
  if (status === 200 && data) {
    return `${label}：HTTP 200，实际提供方 ${data.provider} / ${data.model}，fallbackUsed=${data.fallbackUsed}，attemptCount=${data.attemptCount}，耗时 ${data.latencyMs}ms，requestId=${data.requestId}`
  }
  return `${label}：HTTP ${status} ${message}`
}

/** 降级演示：model=mock-fail → 主提供方 mock 抛可重试异常 → 自动切备用 mock-backup（mock-lite） */
async function runFallbackDemo() {
  demoBusy.value = 'fallback'
  demoLines.value = []
  try {
    const st = (await refreshDemoStatus()) || demoStatus.value
    if (!st) throw new Error('无法获取验收状态')
    const key = st.demoKeys.main.keyValue
    const r = await rawChat(key, {
      model: 'mock-fail',
      messages: [{ role: 'user', content: '降级演示：主提供方失败自动切备用' }],
    })
    pushLine(describeCall('model=mock-fail', r.status, r.message, r.data), r.status === 200 ? 'warning' : 'error')
    if (r.status === 200 && r.data?.fallbackUsed) {
      pushLine(
        '主提供方 mock 失败（可重试异常）→ RoutePlanner 降级链自动切到备用提供方 mock-backup（轻量模型 mock-lite），业务侧无感知；下方日志新增一条「降级 = 是」的记录',
        'success'
      )
    }
    await load()
    await refreshDemoStatus()
  } catch (e) {
    pushLine(`演示出错：${(e as Error).message}`, 'error')
  } finally {
    demoBusy.value = ''
  }
}

/** 熔断演示：mock-fail 连续失败 3 次 → mock 熔断 30s → 再调 mock-fast 时直接跳过 mock 走备用 */
async function runCircuitDemo() {
  demoBusy.value = 'circuit'
  demoLines.value = []
  try {
    await demoResetCircuit() // 保证从 CLOSED 开始，演示可重复
    const st = await refreshDemoStatus()
    if (!st) throw new Error('无法获取验收状态')
    const key = st.demoKeys.main.keyValue
    const threshold = st.chat.failureThreshold
    pushLine(`初始状态：主提供方 mock 熔断状态 CLOSED，连续失败阈值 ${threshold} 次，熔断冷却 ${st.chat.cooldownSeconds}s`, 'info')

    for (let i = 1; i <= threshold; i++) {
      const r = await rawChat(key, {
        model: 'mock-fail',
        messages: [{ role: 'user', content: `熔断演示：第 ${i} 次让主提供方失败` }],
      })
      pushLine(
        `${describeCall(`第 ${i} 次 model=mock-fail`, r.status, r.message, r.data)}（mock 失败计数 ${i}/${threshold}）`,
        r.status === 200 ? 'warning' : 'error'
      )
    }

    const after = await refreshDemoStatus()
    const mc = after?.circuits.find((c) => c.provider === 'mock')
    if (mc) {
      pushLine(
        `触发熔断：mock = ${mc.state}（冷却 ${mc.cooldownSeconds}s，剩余 ${mc.openRemainingSeconds}s）；穿透期间不再请求坏掉的主提供方`,
        mc.state === 'OPEN' ? 'error' : 'warning'
      )
    }

    const r2 = await rawChat(key, {
      model: 'mock-fast',
      messages: [{ role: 'user', content: '熔断后调用：应跳过主提供方直接走备用' }],
    })
    pushLine(describeCall('熔断中调用 model=mock-fast', r2.status, r2.message, r2.data), 'success')
    if (r2.status === 200 && r2.data) {
      pushLine(
        r2.data.fallbackUsed && r2.data.attemptCount === 1
          ? '熔断生效：mock 处于 OPEN 直接被跳过（不计入尝试次数 attemptCount=1）→ 走备用 mock-backup(mock-lite)，fallbackUsed=true'
          : `本次实际走的是 ${r2.data.provider}（熔断可能已过冷却期进入半开/恢复），可点「重置熔断状态」后重试演示`,
        'info'
      )
    }
    await load()
    await refreshDemoStatus()
  } catch (e) {
    pushLine(`演示出错：${(e as Error).message}`, 'error')
  } finally {
    demoBusy.value = ''
  }
}

/** 重置熔断状态（演示后一键恢复 CLOSED） */
async function resetCircuitDemo() {
  demoBusy.value = 'reset'
  try {
    const list = await demoResetCircuit()
    circuits.value = list
    pushLine(`已重置熔断状态：${list.map((c) => `${c.provider}=${c.state}`).join('，')}`, 'success')
    await refreshDemoStatus()
  } catch (e) {
    pushLine(`重置出错：${(e as Error).message}`, 'error')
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
          <span class="demo-title">能力验收演示 · 主备降级链与熔断</span>
          <span class="demo-sub">按钮真实调用 /api/v1/chat，触发后下方日志会刷新出对应记录</span>
        </div>
        <div>
          <el-button
            type="primary"
            plain
            :loading="demoBusy === 'fallback'"
            :disabled="!!demoBusy"
            @click="runFallbackDemo"
          >
            演示：降级（mock-fail → 自动切备用）
          </el-button>
          <el-button
            type="danger"
            plain
            :loading="demoBusy === 'circuit'"
            :disabled="!!demoBusy"
            @click="runCircuitDemo"
          >
            演示：熔断（连续失败 3 次 → 熔断 30s）
          </el-button>
          <el-button :loading="demoBusy === 'reset'" :disabled="!!demoBusy" @click="resetCircuitDemo">
            重置熔断状态
          </el-button>
        </div>
      </div>
      <div class="circuits">
        <span class="circuits-label">熔断器状态（Redis 共享）：</span>
        <el-tag
          v-for="c in circuits"
          :key="c.provider"
          :type="c.state === 'CLOSED' ? 'success' : c.state === 'OPEN' ? 'danger' : 'warning'"
        >
          {{ c.provider }} · {{ c.state }}
          <template v-if="c.state === 'OPEN'">（剩余 {{ c.openRemainingSeconds }}s）</template>
          <template v-else>（连续失败 {{ c.failures }}/{{ c.failureThreshold }}）</template>
        </el-tag>
        <span v-if="!circuits.length" class="demo-sub">加载中…</span>
      </div>
      <div v-if="demoLines.length" class="demo-lines">
        <el-alert
          v-for="(l, i) in demoLines"
          :key="i"
          :type="l.type"
          :closable="false"
          :title="l.text"
          style="margin-top: 6px"
        />
      </div>
    </el-card>

    <el-card>
      <div class="filters">
        <el-input v-model="filters.provider" placeholder="provider（如 mock）" clearable style="width: 170px" />
        <el-select v-model="filters.success" style="width: 130px">
          <el-option label="全部结果" value="" />
          <el-option label="成功" value="true" />
          <el-option label="失败" value="false" />
        </el-select>
        <el-select v-model="filters.apiKeyId" clearable placeholder="全部密钥" style="width: 170px">
          <el-option v-for="k in keys" :key="k.id" :label="`${k.id} · ${k.displayName}`" :value="k.id" />
        </el-select>
        <el-input v-model="filters.startTime" placeholder="开始时间 ISO，如 2026-12-22T10:00:00Z" clearable style="width: 250px" />
        <el-input v-model="filters.endTime" placeholder="结束时间 ISO，如 2026-12-22T11:00:00Z" clearable style="width: 250px" />
        <el-button type="primary" @click="search">查询</el-button>
        <el-button @click="resetFilters">重置</el-button>
      </div>

      <el-table v-loading="loading" :data="rows" style="width: 100%">
        <el-table-column label="调用时间" min-width="165">
          <template #default="{ row }">{{ formatTime(row.createdAt) }}</template>
        </el-table-column>
        <el-table-column label="requestId" min-width="150">
          <template #default="{ row }"><span class="mono">{{ row.requestId }}</span></template>
        </el-table-column>
        <el-table-column prop="apiKeyId" label="密钥ID" width="70" />
        <el-table-column prop="providerName" label="provider" width="100" />
        <el-table-column prop="model" label="model" min-width="120" />
        <el-table-column label="token（入/出/总）" min-width="140">
          <template #default="{ row }">
            <span class="mono">{{ row.promptTokens }} / {{ row.completionTokens }} / {{ row.totalTokens }}</span>
          </template>
        </el-table-column>
        <el-table-column label="耗时" width="80">
          <template #default="{ row }">{{ row.latencyMs }}ms</template>
        </el-table-column>
        <el-table-column label="结果" width="80">
          <template #default="{ row }">
            <el-tag :type="row.success ? 'success' : 'danger'">{{ row.success ? '成功' : '失败' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="降级" width="70">
          <template #default="{ row }">
            <el-tag v-if="row.fallbackUsed" type="warning">是</el-tag>
            <span v-else>-</span>
          </template>
        </el-table-column>
        <el-table-column label="错误信息" min-width="140">
          <template #default="{ row }">{{ row.errorMessage || '-' }}</template>
        </el-table-column>
      </el-table>

      <div class="pager">
        <el-pagination
          layout="total, sizes, prev, pager, next"
          :total="total"
          :current-page="page"
          :page-size="size"
          :page-sizes="[10, 20, 50, 100]"
          @current-change="changePage"
          @size-change="changeSize"
        />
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
  gap: 16px;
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
.circuits {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  margin-top: 12px;
}
.circuits-label {
  color: #6b7280;
  font-size: 12.5px;
}
.demo-lines {
  margin-top: 10px;
}
.filters {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 14px;
}
.mono {
  font-family: ui-monospace, Consolas, monospace;
  font-size: 12px;
}
.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: 14px;
}
</style>
