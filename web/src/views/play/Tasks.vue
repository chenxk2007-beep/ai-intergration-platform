<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  bizCancelTask,
  bizGetTask,
  bizGetTaskHistory,
  bizListTasks,
  bizSubmitTask,
  bizSubscribeTaskEvents,
} from '@/api/biz'
import type { StateHistoryView, TaskView } from '@/types/api'
import { TASK_STATE_LABELS, TASK_STATES, formatTime, stateTagType } from '@/utils/format'

const goal = ref('')
const submitting = ref(false)

const rows = ref<TaskView[]>([])
const total = ref(0)
const page = ref(1)
const size = ref(10)
const stateFilter = ref('')
const loading = ref(false)

// 刚提交的任务：SSE 实时订阅状态
const liveTask = ref<TaskView | null>(null)
let eventController: AbortController | null = null

async function load() {
  loading.value = true
  try {
    const res = await bizListTasks(page.value, size.value, stateFilter.value || undefined)
    rows.value = res.list
    total.value = res.total
  } finally {
    loading.value = false
  }
}

function subscribe(taskId: string) {
  eventController?.abort()
  eventController = new AbortController()
  bizSubscribeTaskEvents(
    taskId,
    {
      onState: (t) => {
        liveTask.value = t
      },
      onDone: (t) => {
        liveTask.value = t
        void load()
      },
      onError: (msg) => {
        ElMessage.error(msg)
      },
    },
    eventController.signal
  ).catch((e: Error) => {
    if (e.name !== 'AbortError') {
      // 网络断开等：保留当前状态展示
    }
  })
}

async function submit() {
  const text = goal.value.trim()
  if (!text) {
    ElMessage.warning('请输入任务目标')
    return
  }
  submitting.value = true
  try {
    const task = await bizSubmitTask(text)
    goal.value = ''
    liveTask.value = task
    subscribe(task.taskId)
    await load()
  } finally {
    submitting.value = false
  }
}

function canCancel(row: TaskView): boolean {
  return ['CREATED', 'GENERATING', 'RETRYING'].includes(row.state)
}

async function cancelTask(row: TaskView) {
  try {
    await ElMessageBox.confirm(`确认取消任务 ${row.taskId}？`, '提示', { type: 'warning' })
  } catch {
    return
  }
  const updated = await bizCancelTask(row.taskId)
  ElMessage.success('已取消')
  if (liveTask.value?.taskId === updated.taskId) {
    liveTask.value = updated
  }
  await load()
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

// 详情 + 历史
const detailVisible = ref(false)
const detailTask = ref<TaskView | null>(null)
const detailHistory = ref<StateHistoryView[]>([])

async function openDetail(row: TaskView) {
  detailVisible.value = true
  detailTask.value = row
  detailHistory.value = []
  try {
    detailTask.value = await bizGetTask(row.taskId)
    detailHistory.value = await bizGetTaskHistory(row.taskId)
  } catch {
    // ignore
  }
}

onMounted(load)
</script>

<template>
  <div>
    <el-card>
      <div class="row">
        <el-input
          v-model="goal"
          type="textarea"
          :rows="2"
          placeholder="输入任务目标，例如：写一篇介绍新产品的推广文章（含「驳回」会触发审查不通过重写）"
        />
        <el-button type="primary" :loading="submitting" @click="submit">提交任务</el-button>
      </div>

      <div v-if="liveTask" class="live">
        <span>实时进度（SSE）：</span>
        <span class="mono">{{ liveTask.taskId }}</span>
        <el-tag :type="stateTagType(liveTask.state)">{{ liveTask.stateLabel }}</el-tag>
        <span class="muted">重试 {{ liveTask.retryCount }} / {{ liveTask.maxRetry }}</span>
      </div>
    </el-card>

    <el-card style="margin-top: 16px">
      <div class="filters">
        <el-select v-model="stateFilter" clearable placeholder="全部状态" style="width: 150px">
          <el-option v-for="s in TASK_STATES" :key="s" :label="TASK_STATE_LABELS[s]" :value="s" />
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
        <el-table-column label="重试" width="80">
          <template #default="{ row }">{{ row.retryCount }} / {{ row.maxRetry }}</template>
        </el-table-column>
        <el-table-column label="更新时间" min-width="165">
          <template #default="{ row }">{{ formatTime(row.updatedAt) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="150">
          <template #default="{ row }">
            <el-button link type="primary" @click="openDetail(row)">详情</el-button>
            <el-button v-if="canCancel(row)" link type="danger" @click="cancelTask(row)">取消</el-button>
          </template>
        </el-table-column>
      </el-table>

      <div class="pager">
        <el-pagination
          layout="total, sizes, prev, pager, next"
          :total="total"
          :current-page="page"
          :page-size="size"
          :page-sizes="[10, 20, 50]"
          @current-change="changePage"
          @size-change="changeSize"
        />
      </div>
    </el-card>

    <el-dialog v-model="detailVisible" title="任务详情" width="760px">
      <template v-if="detailTask">
        <el-descriptions :column="2" border>
          <el-descriptions-item label="taskId">
            <span class="mono">{{ detailTask.taskId }}</span>
          </el-descriptions-item>
          <el-descriptions-item label="状态">
            <el-tag :type="stateTagType(detailTask.state)">{{ detailTask.stateLabel }}</el-tag>
          </el-descriptions-item>
          <el-descriptions-item label="重试">{{ detailTask.retryCount }} / {{ detailTask.maxRetry }}</el-descriptions-item>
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
.row {
  display: flex;
  align-items: flex-start;
  gap: 12px;
}
.live {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
  margin-top: 14px;
  padding: 10px 12px;
  background: #f5f7fa;
  border-radius: 6px;
  font-size: 13px;
}
.muted {
  color: #6b7280;
}
.filters {
  display: flex;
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
