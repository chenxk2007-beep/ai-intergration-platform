<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { adminCreateKey, adminListKeys, adminResetKey, adminSetKeyEnabled } from '@/api/admin'
import type { ApiKeyView } from '@/types/api'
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
</script>

<template>
  <div>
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
