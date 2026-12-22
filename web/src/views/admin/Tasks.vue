<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { adminGetTask, adminGetTaskHistory, adminListKeys, adminListTasks } from '@/api/admin'
import type { ApiKeyView, StateHistoryView, TaskView } from '@/types/api'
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

// 详情 + 历史
const detailVisible = ref(false)
const detailTask = ref<TaskView | null>(null)
const detailHistory = ref<StateHistoryView[]>([])

async function openDetail(row: TaskView) {
  detailVisible.value = true
  detailTask.value = row
  detailHistory.value = []
  try {
    detailTask.value = await adminGetTask(row.taskId)
    detailHistory.value = await adminGetTaskHistory(row.taskId)
  } catch {
    // 错误提示由拦截器统一处理
  }
}

onMounted(async () => {
  try {
    keys.value = await adminListKeys()
  } catch {
    // ignore
  }
  await load()
})
</script>

<template>
  <div>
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

    <el-dialog v-model="detailVisible" title="任务详情" width="760px">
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
