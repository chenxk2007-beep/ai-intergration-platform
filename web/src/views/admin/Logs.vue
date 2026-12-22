<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { adminListKeys, adminListLogs } from '@/api/admin'
import type { ApiKeyView, UsageLogView } from '@/types/api'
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
})
</script>

<template>
  <div>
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
