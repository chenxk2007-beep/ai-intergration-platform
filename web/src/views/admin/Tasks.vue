<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { adminGetTask, adminGetTaskHistory, adminListKeys, adminListTasks } from '@/api/admin'
import { demoBreakpointTask, demoGetStatus, demoGetTaskSteps, rawCancelTask, rawSubmitTask } from '@/api/demo'
import type { ApiKeyView, DemoStatus, StateHistoryView, TaskStepView, TaskView } from '@/types/api'
import { TASK_STATE_LABELS, TASK_STATES, formatTime, stateTagType } from '@/utils/format'

const loading = ref(false)
const rows = ref<TaskView[]>([])
const total = ref(0)
const page = ref(1)
const size = ref(20)
const stateFilter = ref('')
const apiKeyId = ref<number | undefined>(undefined)
const keys = ref<ApiKeyView[]>([])

async function load() {
  loading.value = true
  try {
    const res = await adminListTasks({
      page: page.value,
      size: size.value,
      state: stateFilter.value || undefined,
      apiKeyId: apiKeyId.value,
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

function changePage(p: number) {
  page.value = p
  void load()
}

function changeSize(s: number) {
  size.value = s
  page.value = 1
  void load()
}

// 详情 + 历史 + 步骤表
const detailVisible = ref(false)
const detailTask = ref<TaskView | null>(null)
const detailHistory = ref<StateHistoryView[]>([])
const detailSteps = ref<TaskStepView[]>([])

// 轮询（验收演示时实时刷新详情/历史/步骤，直到任务终态）
let pollTimer: number | null = null
let pollDeadline = 0

function stopPolling() {
  if (pollTimer !== null) {
    window.clearInterval(pollTimer)
    pollTimer = null
  }
}

onBeforeUnmount(stopPolling)

function startPolling(taskId: string, onFinish?: (t: TaskView) => void) {
  stopPolling()
  pollDeadline = Date.now() + 20000
  const tick = async () => {
    try {
      const [task, history, steps] = await Promise.all([
        adminGetTask(taskId),
        adminGetTaskHistory(taskId),
        demoGetTaskSteps(taskId),
      ])
      if (detailTask.value?.taskId === taskId) {
        detailTask.value = task
        detailHistory.value = history
        detailSteps.value = steps
      }
      if (task.finished) {
        stopPolling()
        await load()
        onFinish?.(task)
      } else if (Date.now() > pollDeadline) {
        stopPolling()
      }
    } catch {
      stopPolling()
    }
  }
  void tick()
  pollTimer = window.setInterval(tick, 350)
}

async function openDetail(row: TaskView) {
  stopPolling()
  detailVisible.value = true
  detailTask.value = row
  detailHistory.value = []
  detailSteps.value = []
  try {
    detailTask.value = await adminGetTask(row.taskId)
  } catch {
    // 错误提示由拦截器统一处理
  }
  try {
    detailHistory.value = await adminGetTaskHistory(row.taskId)
  } catch {
    // ignore
  }
  try {
    detailSteps.value = await demoGetTaskSteps(row.taskId)
  } catch {
    // ignore
  }
}

// ---------- 验收演示：多步任务编排 ----------
type DemoLineType = 'success' | 'warning' | 'error' | 'info'
interface DemoLine {
  text: string
  type: DemoLineType
}
type DemoKind = 'normal' | 'reject' | 'cancel' | 'breakpoint'

const demoStatus = ref<DemoStatus | null>(null)
const demoBusy = ref<'' | DemoKind>('')
const demoLines = ref<DemoLine[]>([])

function pushLine(text: string, type: DemoLineType = 'info') {
  demoLines.value.push({ text, type })
}

function openDemoDetail(row: TaskView) {
  detailVisible.value = true
  detailTask.value = row
  detailHistory.value = []
  detailSteps.value = []
}

async function runTaskDemo(kind: DemoKind) {
  demoBusy.value = kind
  demoLines.value = []
  try {
    const st = demoStatus.value || (await demoGetStatus())
    demoStatus.value = st
    const key = st.demoKeys.main.keyValue

    if (kind === 'breakpoint') {
      const r = await demoBreakpointTask()
      pushLine(
        `已构造断点任务 ${r.taskId}：state=GENERATING，generate 步骤已 SUCCEEDED（attempt=1），租约为空（视为进程崩溃、租约过期）→ 立刻回扫续跑`,
        'info'
      )
      const task = await adminGetTask(r.taskId)
      openDemoDetail(task)
      startPolling(r.taskId, (t) => {
        pushLine(
          `续跑结束：${t.stateLabel}；generate 步骤 attempt 保持 1（没有重跑），直接复用落库的预置初稿 → review → finalize → ${t.stateLabel}`,
          t.state === 'COMPLETED' ? 'success' : 'warning'
        )
      })
      return
    }

    let goal = ''
    if (kind === 'normal') goal = '验收演示：写一篇 AI 接入平台上线的产品介绍短文'
    if (kind === 'reject') goal = '验收演示：审查驳回演示（目标里含「驳回」会触发审查不通过并重写 3 次）'
    if (kind === 'cancel') goal = '验收演示：提交后立即取消的任务'

    const r = await rawSubmitTask(key, goal)
    if (r.status !== 200 || !r.data) {
      pushLine(`提交失败：HTTP ${r.status} ${r.message}`, 'error')
      return
    }
    const task = r.data
    pushLine(`提交成功：${task.taskId}（初始状态 ${task.stateLabel}）→ SSE 实时流转：已创建 → 生成中 → 审查中 → 定稿中 → 已完成`, 'info')

    if (kind === 'cancel') {
      const c = await rawCancelTask(key, task.taskId)
      if (c.status === 200 && c.data) {
        pushLine(`立即取消成功：HTTP 200 → 状态 ${c.data.stateLabel}（只有 CREATED / GENERATING / RETRYING 可取消）`, 'success')
      } else {
        pushLine(`取消未成功：HTTP ${c.status} ${c.message}（任务跑得太快，已进入 REVIEWING / FINALIZING 不可取消或已终态）`, 'warning')
      }
    }

    openDemoDetail(task)
    startPolling(task.taskId, (t) => {
      if (kind === 'normal') {
        pushLine(`任务完成：${t.stateLabel}，重试 ${t.retryCount}/${t.maxRetry}；步骤表 3 步均 SUCCEEDED`, t.state === 'COMPLETED' ? 'success' : 'warning')
      } else if (kind === 'reject') {
        pushLine(
          `任务结束：${t.stateLabel}，重试 ${t.retryCount}/${t.maxRetry}；看时间线里 GENERATING → REVIEWING → RETRYING 循环，步骤表 generate / review 的 attempt 会被重置累加到 ${t.retryCount + 1}`,
          t.state === 'FAILED' ? 'success' : 'warning'
        )
      } else if (kind === 'cancel') {
        pushLine(`最终状态：${t.stateLabel}`, t.state === 'CANCELLED' ? 'success' : 'info')
      }
    })
  } catch (e) {
    pushLine(`演示出错：${(e as Error).message}`, 'error')
  } finally {
    demoBusy.value = ''
  }
}

onMounted(async () => {
  try {
    keys.value = await adminListKeys()
  } catch {
    // ignore
  }
  await load()
  try {
    demoStatus.value = await demoGetStatus()
  } catch {
    // ignore
  }
})
</script>

<template>
  <div>
    <el-card class="demo-card">
      <div class="demo-head">
        <div>
          <span class="demo-title">能力验收演示 · 多步任务编排（任务级 + 步骤级两级状态机）</span>
          <span class="demo-sub">按钮真实提交/取消任务，弹窗内实时展示状态流转时间线、步骤表 ai_task_step 与断点续跑</span>
        </div>
        <div>
          <el-button
            type="primary"
            plain
            :loading="demoBusy === 'normal'"
            :disabled="!!demoBusy"
            @click="runTaskDemo('normal')"
          >
            提交正常任务（自动完成）
          </el-button>
          <el-button
            type="warning"
            plain
            :loading="demoBusy === 'reject'"
            :disabled="!!demoBusy"
            @click="runTaskDemo('reject')"
          >
            提交驳回任务（重试 3 次 → 失败）
          </el-button>
          <el-button
            type="info"
            plain
            :loading="demoBusy === 'cancel'"
            :disabled="!!demoBusy"
            @click="runTaskDemo('cancel')"
          >
            提交后立即取消
          </el-button>
          <el-button
            type="danger"
            plain
            :loading="demoBusy === 'breakpoint'"
            :disabled="!!demoBusy"
            @click="runTaskDemo('breakpoint')"
          >
            断点续跑演示
          </el-button>
        </div>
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
        <el-select v-model="stateFilter" clearable placeholder="全部状态" style="width: 150px">
          <el-option v-for="s in TASK_STATES" :key="s" :label="TASK_STATE_LABELS[s]" :value="s" />
        </el-select>
        <el-select v-model="apiKeyId" clearable placeholder="全部密钥" style="width: 170px">
          <el-option v-for="k in keys" :key="k.id" :label="`${k.id} · ${k.displayName}`" :value="k.id" />
        </el-select>
        <el-button type="primary" @click="search">查询</el-button>
        <el-button @click="load">刷新</el-button>
      </div>

      <el-table v-loading="loading" :data="rows" style="width: 100%">
        <el-table-column label="taskId" min-width="170">
          <template #default="{ row }"><span class="mono">{{ row.taskId }}</span></template>
        </el-table-column>
        <el-table-column prop="goal" label="任务目标" min-width="200" show-overflow-tooltip />
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <el-tag :type="stateTagType(row.state)">{{ row.stateLabel }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="apiKeyId" label="密钥ID" width="70" />
        <el-table-column label="重试" width="80">
          <template #default="{ row }">{{ row.retryCount }} / {{ row.maxRetry }}</template>
        </el-table-column>
        <el-table-column label="更新时间" min-width="165">
          <template #default="{ row }">{{ formatTime(row.updatedAt) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="90">
          <template #default="{ row }">
            <el-button link type="primary" @click="openDetail(row)">详情</el-button>
          </template>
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

    <el-dialog v-model="detailVisible" title="任务详情" width="820px" @close="stopPolling">
      <template v-if="detailTask">
        <el-descriptions :column="2" border>
          <el-descriptions-item label="taskId">
            <span class="mono">{{ detailTask.taskId }}</span>
          </el-descriptions-item>
          <el-descriptions-item label="状态">
            <el-tag :type="stateTagType(detailTask.state)">{{ detailTask.stateLabel }}</el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="apiKeyId">{{ detailTask.apiKeyId }}</el-descriptions-item>
          <el-descriptions-item label="重试">{{ detailTask.retryCount }} / {{ detailTask.maxRetry }}</el-descriptions-item>
          <el-descriptions-item label="创建时间">{{ formatTime(detailTask.createdAt) }}</el-descriptions-item>
          <el-descriptions-item label="更新时间">{{ formatTime(detailTask.updatedAt) }}</el-descriptions-item>
          <el-descriptions-item label="任务目标" :span="2">{{ detailTask.goal }}</el-descriptions-item>
          <el-descriptions-item v-if="detailTask.draftContent" label="初稿" :span="2">
            <div class="content-box">{{ detailTask.draftContent }}</div>
          </el-descriptions-item>
          <el-descriptions-item v-if="detailTask.finalContent" label="定稿" :span="2">
            <div class="content-box">{{ detailTask.finalContent }}</div>
          </el-descriptions-item>
          <el-descriptions-item v-if="detailTask.lastReviewComment" label="最近审查意见" :span="2">
            {{ detailTask.lastReviewComment }}
          </el-descriptions-item>
          <el-descriptions-item v-if="detailTask.lastError" label="最近错误" :span="2">
            {{ detailTask.lastError }}
          </el-descriptions-item>
        </el-descriptions>

        <h4 class="history-title">步骤级状态机（ai_task_step · 断点续跑依据）</h4>
        <el-table :data="detailSteps" size="small" max-height="200">
          <el-table-column prop="seq" label="#" width="44" />
          <el-table-column prop="stepName" label="步骤" width="96" />
          <el-table-column label="状态" width="104">
            <template #default="{ row }">
              <el-tag
                :type="row.status === 'SUCCEEDED' ? 'success' : row.status === 'RUNNING' ? 'primary' : row.status === 'FAILED' ? 'danger' : 'info'"
              >
                {{ row.status }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="attempt" width="80">
            <template #default="{ row }">{{ row.attempt }}</template>
          </el-table-column>
          <el-table-column label="产物 output" min-width="240" show-overflow-tooltip>
            <template #default="{ row }">{{ row.output || '-' }}</template>
          </el-table-column>
          <el-table-column label="更新时间" min-width="150">
            <template #default="{ row }">{{ formatTime(row.updatedAt) }}</template>
          </el-table-column>
        </el-table>

        <h4 class="history-title">状态流转历史</h4>
        <el-table :data="detailHistory" size="small" max-height="220">
          <el-table-column label="从" width="110">
            <template #default="{ row }">{{ row.fromState || '∅' }}</template>
          </el-table-column>
          <el-table-column prop="toState" label="到" width="110" />
          <el-table-column prop="event" label="事件" width="120" />
          <el-table-column prop="detail" label="说明" min-width="180" show-overflow-tooltip />
          <el-table-column label="时间" min-width="150">
            <template #default="{ row }">{{ formatTime(row.createdAt) }}</template>
          </el-table-column>
        </el-table>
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
.content-box {
  white-space: pre-wrap;
  line-height: 1.5;
}
.history-title {
  margin: 18px 0 8px;
  font-size: 14px;
}
</style>
