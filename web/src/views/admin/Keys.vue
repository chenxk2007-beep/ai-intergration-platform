<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { adminCreateKey, adminListKeys, adminResetKey, adminSetKeyEnabled } from '@/api/admin'
import { demoFillBudget, demoGetStatus, demoResetBudget, rawChat } from '@/api/demo'
import type { ApiKeyView, DemoStatus } from '@/types/api'
import QuotaBar from '@/components/QuotaBar.vue'
import { formatTime, maskKey } from '@/utils/format'

const list = ref<ApiKeyView[]>([])
const loading = ref(false)

async function load() {
  loading.value = true
  try {
    list.value = await adminListKeys()
  } finally {
    loading.value = false
  }
}

onMounted(load)

// ---------- 新建 ----------
const createVisible = ref(false)
const createName = ref('')
const createQuota = ref(1000000)
const creating = ref(false)
const createdKey = ref<ApiKeyView | null>(null)

function openCreate() {
  createName.value = ''
  createQuota.value = 1000000
  createVisible.value = true
}

async function doCreate() {
  const name = createName.value.trim()
  if (!name) {
    ElMessage.warning('请输入密钥名称')
    return
  }
  if (!createQuota.value || createQuota.value <= 0) {
    ElMessage.warning('额度必须大于 0')
    return
  }
  creating.value = true
  try {
    const created = await adminCreateKey(name, createQuota.value)
    createVisible.value = false
    createdKey.value = created
    await load()
  } finally {
    creating.value = false
  }
}

async function copyKey() {
  if (!createdKey.value) return
  try {
    await navigator.clipboard.writeText(createdKey.value.keyValue)
    ElMessage.success('已复制到剪贴板')
  } catch {
    ElMessage.warning('复制失败，请手动选中复制')
  }
}

function closeCreatedDialog() {
  createdKey.value = null
}

// ---------- 启用/禁用、重置 ----------
async function toggleEnabled(row: ApiKeyView) {
  const target = !row.enabled
  try {
    await ElMessageBox.confirm(`确认${target ? '启用' : '禁用'}密钥「${row.displayName}」？`, '提示', {
      type: 'warning',
    })
  } catch {
    return
  }
  await adminSetKeyEnabled(row.id, target)
  ElMessage.success(target ? '已启用' : '已禁用')
  await load()
}

async function resetUsage(row: ApiKeyView) {
  try {
    await ElMessageBox.confirm(
      `确认重置密钥「${row.displayName}」的已用额度？该操作不可撤销。`,
      '提示',
      { type: 'warning' }
    )
  } catch {
    return
  }
  await adminResetKey(row.id)
  ElMessage.success('已重置用量')
  await load()
}

function statusTag(row: ApiKeyView): { label: string; type: 'success' | 'warning' | 'danger' } {
  if (!row.enabled) return { label: '已禁用', type: 'danger' }
  if (row.remainingTokens <= 0) return { label: '额度已用完', type: 'warning' }
  return { label: '正常', type: 'success' }
}

// ---------- 验收演示：额度不足 402 / 每日预算 402 ----------
interface DemoStep {
  title: string
  status: number
  message: string
  detail: string
  ok: boolean
}

const demoStatus = ref<DemoStatus | null>(null)
const demoBusy = ref<'' | 'quota' | 'budget'>('')
const demoTitle = ref('')
const demoSteps = ref<DemoStep[]>([])
const demoNote = ref('')

async function loadDemoStatus(): Promise<DemoStatus> {
  if (!demoStatus.value) {
    demoStatus.value = await demoGetStatus()
  }
  return demoStatus.value
}

/** 额度不足 402 演示：用「验收演示-小额度」（总额度 30）先成功消耗一次 → 第 2 次被 402 拦截 */
async function runQuotaDemo() {
  demoBusy.value = 'quota'
  demoTitle.value = '额度不足 402 演示（密钥总额度配额）'
  demoSteps.value = []
  demoNote.value = ''
  try {
    const st = await loadDemoStatus()
    const small = st.demoKeys.small
    await adminResetKey(small.id) // 已用额度清零，保证每次演示可重复
    const r1 = await rawChat(small.keyValue, {
      model: 'mock-fast',
      messages: [{ role: 'user', content: '额度演示：第 1 次调用（成功并消耗额度）' }],
    })
    demoSteps.value.push({
      title: `第 1 次调用（密钥「${small.displayName}」总额度 ${small.quotaTokens} token）`,
      status: r1.status,
      message: r1.message,
      detail: r1.data ? `消耗 ${r1.data.usage.totalTokens} token → 已用超过总额度 ${small.quotaTokens}` : '',
      ok: r1.status === 200,
    })
    const r2 = await rawChat(small.keyValue, {
      model: 'mock-fast',
      messages: [{ role: 'user', content: '额度演示：第 2 次调用（应被 402 拦截）' }],
    })
    demoSteps.value.push({
      title: '第 2 次调用（额度已用完）',
      status: r2.status,
      message: r2.message,
      detail: r2.status === 402 ? '配额检查：usedTokens >= quotaTokens → 402「额度不足」' : '',
      ok: r2.status === 402,
    })
    demoNote.value = '密钥总额度是整个生命周期的累计上限；用完后该密钥的所有对话调用都会被 402 拦截（任务接口不受此限制）。'
    await load()
  } catch (e) {
    demoNote.value = `演示出错：${(e as Error).message}`
  } finally {
    demoBusy.value = ''
  }
}

/** 每日预算 402 演示：验收接口把「验收演示专用」今日预算记为用满 → 调用 402 → 清掉 → 调用恢复 200 */
async function runBudgetDemo() {
  demoBusy.value = 'budget'
  demoTitle.value = '每日预算硬上限 402 演示（按 UTC 自然日重置）'
  demoSteps.value = []
  demoNote.value = ''
  let filled = false
  try {
    const st = await loadDemoStatus()
    const main = st.demoKeys.main
    const fill = await demoFillBudget()
    filled = true
    demoSteps.value.push({
      title: `① 把「${main.displayName}」今日预算记为已用满`,
      status: 200,
      message: 'ok',
      detail: `Redis ${fill.redisKey} = ${fill.used} / 上限 ${fill.limit}，TTL ${fill.ttlSeconds}s`,
      ok: true,
    })
    const r1 = await rawChat(main.keyValue, {
      model: 'mock-fast',
      messages: [{ role: 'user', content: '每日预算演示：预算已用满时调用' }],
    })
    demoSteps.value.push({
      title: '② 调用 /api/v1/chat（今日预算已用满）',
      status: r1.status,
      message: r1.message,
      detail: r1.status === 402 ? 'DailyBudgetService.hasBudget() → false → 402「今日预算已用完」' : '',
      ok: r1.status === 402,
    })
    const reset = await demoResetBudget()
    filled = false
    demoSteps.value.push({
      title: '③ 清除今日预算计数（恢复正常）',
      status: 200,
      message: 'ok',
      detail: `Redis ${reset.redisKey} 已删除：${reset.deleted}`,
      ok: true,
    })
    const r2 = await rawChat(main.keyValue, {
      model: 'mock-fast',
      messages: [{ role: 'user', content: '每日预算演示：清除后恢复正常调用' }],
    })
    demoSteps.value.push({
      title: '④ 再次调用 /api/v1/chat（已恢复）',
      status: r2.status,
      message: r2.message,
      detail: r2.data ? `成功，消耗 ${r2.data.usage.totalTokens} token` : '',
      ok: r2.status === 200,
    })
    demoNote.value = `每日预算按密钥、按 UTC 自然日硬上限拦截（当前 ${fill.limit} token/密钥/天）：即使总额度还很充足，当天用满也会 402，防止夜间异常死循环刷爆账户预算。`
    await load()
  } catch (e) {
    demoNote.value = `演示出错：${(e as Error).message}`
  } finally {
    if (filled) {
      try {
        await demoResetBudget()
      } catch {
        // 收尾失败忽略
      }
    }
    demoBusy.value = ''
  }
}
</script>

<template>
  <div>
    <el-card class="demo-card">
      <div class="demo-head">
        <div>
          <span class="demo-title">能力验收演示 · 配额与预算硬上限</span>
          <span class="demo-sub">按钮会真实调用接口，结果展示真实 HTTP 状态码（使用自动创建的验收演示密钥，不污染业务密钥）</span>
        </div>
        <div>
          <el-button
            type="warning"
            plain
            :loading="demoBusy === 'quota'"
            :disabled="!!demoBusy"
            @click="runQuotaDemo"
          >
            演示：额度不足 402
          </el-button>
          <el-button
            type="danger"
            plain
            :loading="demoBusy === 'budget'"
            :disabled="!!demoBusy"
            @click="runBudgetDemo"
          >
            演示：每日预算 402
          </el-button>
        </div>
      </div>
      <template v-if="demoSteps.length">
        <div class="demo-title-line">{{ demoTitle }}</div>
        <el-table :data="demoSteps" size="small" border style="margin-top: 8px">
          <el-table-column type="index" label="#" width="44" />
          <el-table-column prop="title" label="步骤" min-width="230" />
          <el-table-column label="HTTP 状态" width="96">
            <template #default="{ row }">
              <el-tag :type="row.ok ? 'success' : row.status === 402 ? 'warning' : 'danger'">{{ row.status }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="message" label="响应 message" width="150" />
          <el-table-column prop="detail" label="说明" min-width="240" show-overflow-tooltip />
        </el-table>
        <p v-if="demoNote" class="demo-note">{{ demoNote }}</p>
      </template>
    </el-card>

    <el-card>
      <div class="toolbar">
        <span class="title">密钥管理</span>
        <div>
          <el-button :loading="loading" @click="load">刷新</el-button>
          <el-button type="primary" @click="openCreate">新建密钥</el-button>
        </div>
      </div>

      <el-table v-loading="loading" :data="list" style="width: 100%">
        <el-table-column prop="id" label="ID" width="60" />
        <el-table-column prop="displayName" label="名称" min-width="120" />
        <el-table-column label="密钥" min-width="190">
          <template #default="{ row }">
            <span class="mono">{{ maskKey(row.keyValue) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="120">
          <template #default="{ row }">
            <el-tag :type="statusTag(row).type">{{ statusTag(row).label }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="用量（已用/总量）" min-width="230">
          <template #default="{ row }">
            <div class="usage">
              <QuotaBar :ratio="row.usageRatio" />
              <span class="mono">{{ row.usedTokens }} / {{ row.quotaTokens }}</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="创建时间" min-width="170">
          <template #default="{ row }">{{ formatTime(row.createdAt) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="190" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="toggleEnabled(row)">
              {{ row.enabled ? '禁用' : '启用' }}
            </el-button>
            <el-button link type="warning" @click="resetUsage(row)">重置用量</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <!-- 新建弹窗 -->
    <el-dialog v-model="createVisible" title="新建密钥" width="420px">
      <el-form label-width="70px">
        <el-form-item label="名称">
          <el-input v-model="createName" placeholder="例如：市场部" />
        </el-form-item>
        <el-form-item label="额度">
          <el-input-number v-model="createQuota" :min="1" :step="100000" style="width: 100%" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createVisible = false">取消</el-button>
        <el-button type="primary" :loading="creating" @click="doCreate">创建</el-button>
      </template>
    </el-dialog>

    <!-- 新建成功：完整密钥只展示一次 -->
    <el-dialog
      :model-value="!!createdKey"
      title="新密钥已创建"
      width="580px"
      :close-on-click-modal="false"
      @update:model-value="closeCreatedDialog"
    >
      <template v-if="createdKey">
        <el-alert
          type="warning"
          :closable="false"
          title="完整密钥只展示这一次，请立即复制保存；关闭后列表只显示打码。"
        />
        <div class="full-key">{{ createdKey.keyValue }}</div>
        <div class="key-meta">名称：{{ createdKey.displayName }} · 额度：{{ createdKey.quotaTokens }}</div>
      </template>
      <template #footer>
        <el-button type="primary" @click="copyKey">复制密钥</el-button>
        <el-button @click="closeCreatedDialog">我已保存，关闭</el-button>
      </template>
    </el-dialog>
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
.demo-title-line {
  margin-top: 12px;
  font-size: 13.5px;
  font-weight: 600;
  color: #374151;
}
.demo-note {
  margin: 8px 0 0;
  color: #6b7280;
  font-size: 12.5px;
}
.toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 14px;
}
.title {
  font-size: 16px;
  font-weight: 600;
}
.mono {
  font-family: ui-monospace, Consolas, monospace;
  font-size: 12.5px;
}
.usage {
  display: flex;
  align-items: center;
  gap: 8px;
}
.full-key {
  margin: 14px 0 8px;
  padding: 12px 14px;
  background: #f5f7fa;
  border: 1px dashed #c0c4cc;
  border-radius: 6px;
  font-family: ui-monospace, Consolas, monospace;
  font-size: 16px;
  word-break: break-all;
  user-select: all;
}
.key-meta {
  color: #6b7280;
  font-size: 13px;
}
</style>
