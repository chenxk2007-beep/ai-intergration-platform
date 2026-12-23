<script setup lang="ts">
import { ref, watch } from 'vue'
import { demoGetStatus } from '@/api/demo'
import type { DemoStatus, ProviderInfo } from '@/types/api'

/**
 * 技术栈自检弹窗（管理台顶栏「技术栈自检」按钮打开）：
 *   - 运行时状态全部来自后端 GET /api/v1/admin/demo/status（真实探测，不是写死的文字）
 *   - 展示：模型提供方注册情况（含 OpenAI 兼容 / Spring AI）、MySQL 表行数、Redis 配置、
 *           RabbitMQ 开关与队列、熔断器状态、Docker 部署 / 接口契约等
 */
const props = defineProps<{ modelValue: boolean }>()
const emit = defineEmits<{ (e: 'update:modelValue', value: boolean): void }>()

const loading = ref(false)
const error = ref('')
const status = ref<DemoStatus | null>(null)

async function load() {
  loading.value = true
  error.value = ''
  try {
    status.value = await demoGetStatus()
  } catch (e) {
    error.value = (e as Error).message || '加载失败'
  } finally {
    loading.value = false
  }
}

watch(
  () => props.modelValue,
  (visible) => {
    if (visible) void load()
  }
)

function providerState(p: ProviderInfo): string {
  if (p.registered) return '已注册'
  if (!p.enabled) return '已关闭'
  if (p.type !== 'mock' && !p.apiKeyConfigured) return '未注册（未配置 apiKey）'
  return '未注册'
}

function springAi(): ProviderInfo | undefined {
  return status.value?.providers.find((p) => p.type === 'spring-ai')
}

function tableText(): string {
  const t = status.value?.tables || {}
  return Object.entries(t)
    .map(([k, v]) => `${k}: ${v}`)
    .join(' · ')
}
</script>

<template>
  <el-dialog
    :model-value="modelValue"
    title="技术栈自检（运行时状态）"
    width="880px"
    @update:model-value="emit('update:modelValue', $event)"
  >
    <div v-loading="loading" class="body">
      <el-alert v-if="error" type="error" :closable="false" :title="error" />

      <template v-if="status">
        <!-- 模型提供方 -->
        <h4>多厂商模型统一适配（ChatProvider 统一接口 + 注册表）</h4>
        <el-table :data="status.providers" size="small" border>
          <el-table-column prop="name" label="提供方" width="150" />
          <el-table-column prop="type" label="类型" width="140" />
          <el-table-column prop="priority" label="优先级" width="70" />
          <el-table-column label="模型" min-width="160">
            <template #default="{ row }">{{ row.models.join(', ') }}</template>
          </el-table-column>
          <el-table-column label="超时分层（connect / 单次）" width="170">
            <template #default="{ row }">{{ row.connectTimeoutMs }} / {{ row.timeoutMs }} ms</template>
          </el-table-column>
          <el-table-column label="状态" width="170">
            <template #default="{ row }">
              <el-tag :type="row.registered ? 'success' : 'info'">{{ providerState(row) }}</el-tag>
            </template>
          </el-table-column>
        </el-table>
        <p class="tip">
          路由总预算 {{ status.chat.totalBudgetMs }} ms · 降级链最多尝试 {{ status.chat.maxAttempts }} 家 ·
          OpenAI 兼容 / Spring AI 提供方需配置 LLM_API_KEY 后重启启用
        </p>

        <!-- 运行时组件 -->
        <h4>运行时组件自检</h4>
        <el-descriptions :column="1" border size="small">
          <el-descriptions-item label="Spring Boot 4.1.4 / RESTful API">
            <el-tag type="success">运行中</el-tag>
            <span class="desc">统一响应 {code, message, data} · 全局异常处理 · 参数校验 · 5 份接口契约</span>
          </el-descriptions-item>
          <el-descriptions-item label="MySQL 8.4 + MyBatis-Plus 3.5.19">
            <el-tag :type="status.mysqlReachable ? 'success' : 'danger'">
              {{ status.mysqlReachable ? '连接正常' : '不可用' }}
            </el-tag>
            <span class="desc">BaseMapper / LambdaQueryWrapper · 表行数：{{ tableText() }}</span>
          </el-descriptions-item>
          <el-descriptions-item label="Redis 7（Lua 令牌桶 / 熔断 / 每日预算）">
            <el-tag :type="status.redisReachable ? 'success' : 'danger'">
              {{ status.redisReachable ? '连接正常' : '不可用' }}
            </el-tag>
            <span class="desc">
              令牌桶 {{ status.rateLimit.enabled ? '启用' : '关闭' }}（容量 {{ status.rateLimit.capacity }}，每秒补
              {{ status.rateLimit.refillPerSecond }}）· 每日预算 {{ status.chat.dailyBudgetTokens }} token/密钥/天
            </span>
          </el-descriptions-item>
          <el-descriptions-item label="Spring AI 2.1.1 适配器">
            <template v-if="springAi()">
              <el-tag :type="springAi()!.registered ? 'success' : 'warning'">
                {{ springAi()!.registered ? '已注册（type: spring-ai）' : '未启用（未配置 LLM_API_KEY）' }}
              </el-tag>
              <span class="desc">OpenAiChatModel + ChatClient · 提供方 {{ springAi()!.name }}</span>
            </template>
            <span v-else class="desc">未配置 spring-ai 提供方</span>
          </el-descriptions-item>
          <el-descriptions-item label="RabbitMQ 3 高可靠投递">
            <el-tag :type="status.rabbit.reachable ? 'success' : 'danger'">
              Broker {{ status.rabbit.reachable ? '可达' : '不可达' }}
            </el-tag>
            <el-tag :type="status.rabbit.enabled ? 'success' : 'info'" style="margin-left: 6px">
              {{ status.rabbit.enabled ? 'TASK_MQ_ENABLED=true（任务走 MQ）' : 'TASK_MQ_ENABLED=false（当前走线程池）' }}
            </el-tag>
            <div class="desc">
              持久化消息 + 发布确认 + 手动 ack + 死信队列：{{ status.rabbit.exchange }} →
              {{ status.rabbit.dispatchQueue }}（积压 {{ status.rabbit.dispatchMessages ?? '-' }}，消费者
              {{ status.rabbit.dispatchConsumers ?? '-' }}）· 死信 {{ status.rabbit.dlq }}（{{ status.rabbit.dlqMessages ?? '-' }}）
            </div>
          </el-descriptions-item>
          <el-descriptions-item label="部署 / 工程化">
            <el-tag type="success">Docker Compose 一键全栈</el-tag>
            <span class="desc">Dockerfile 多阶段构建（node → maven → JRE 单端口 8080）· app + mysql + redis + rabbitmq · 任务租约
              {{ status.task.leaseSeconds }}s / 心跳 {{ status.task.heartbeatIntervalMs }}ms / 回收扫描
              {{ status.task.recoveryScanIntervalMs }}ms</span>
          </el-descriptions-item>
        </el-descriptions>

        <!-- 熔断器状态 -->
        <h4>熔断器状态（Redis 共享，三态：CLOSED / OPEN / HALF_OPEN）</h4>
        <div class="circuits">
          <el-tag
            v-for="c in status.circuits"
            :key="c.provider"
            :type="c.state === 'CLOSED' ? 'success' : c.state === 'OPEN' ? 'danger' : 'warning'"
          >
            {{ c.provider }}：{{ c.state }}
            <template v-if="c.state === 'OPEN'">（剩余 {{ c.openRemainingSeconds }}s）</template>
            <template v-else>（连续失败 {{ c.failures }}/{{ c.failureThreshold }}）</template>
          </el-tag>
        </div>
      </template>
    </div>

    <template #footer>
      <el-button :loading="loading" @click="load">刷新自检</el-button>
      <el-button type="primary" @click="emit('update:modelValue', false)">关闭</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.body {
  min-height: 120px;
}
h4 {
  margin: 16px 0 8px;
  font-size: 14px;
}
h4:first-child {
  margin-top: 0;
}
.tip {
  color: #6b7280;
  font-size: 12.5px;
  margin: 8px 0 0;
}
.desc {
  color: #6b7280;
  font-size: 12.5px;
  margin-left: 8px;
}
.circuits {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}
</style>
