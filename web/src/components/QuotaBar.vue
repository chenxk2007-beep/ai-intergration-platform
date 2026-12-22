<script setup lang="ts">
import { computed } from 'vue'

const props = defineProps<{ ratio: number }>()
// 配色：可用部分=绿（底色），已用部分=灰（覆盖条）
const pct = computed(() => Math.max(0, Math.min(1, props.ratio)) * 100)
</script>

<template>
  <div class="quota-bar" :title="`已用 ${pct.toFixed(1)}%`">
    <div class="used" :style="{ width: pct + '%' }"></div>
  </div>
</template>

<style scoped>
.quota-bar {
  width: 110px;
  height: 8px;
  border-radius: 4px;
  background: #1baf7a;
  overflow: hidden;
}
.quota-bar .used {
  height: 100%;
  background: #909399;
  border-radius: 4px;
}
</style>
