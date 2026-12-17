<template>
  <el-drawer :model-value="modelValue" direction="rtl" size="min(640px, 92vw)" destroy-on-close @update:model-value="$emit('update:modelValue', $event)">
    <template #header>
      <div>
        <div class="drawer-kicker">JSON 详情</div>
        <div class="drawer-title">{{ title }}</div>
        <div v-if="subtitle" class="muted">{{ subtitle }}</div>
      </div>
    </template>
    <div class="drawer-tools">
      <el-button size="small" :disabled="!safeData" @click="copy">复制 JSON</el-button>
    </div>
    <div v-if="loading" class="table-empty">正在加载…</div>
    <el-alert v-else-if="error" :title="error" type="error" :closable="false" show-icon />
    <pre v-else-if="safeData" class="json-view tall">{{ pretty(safeData) }}</pre>
  </el-drawer>
</template>

<script setup>
import { computed } from 'vue'
import { ElMessage } from 'element-plus'
import { copyText, pretty, sanitizeForDisplay } from '@/utils/format'

const props = defineProps({
  modelValue: Boolean,
  title: { type: String, default: '详情' },
  subtitle: { type: String, default: '' },
  data: { type: [Object, Array], default: null },
  loading: Boolean,
  error: { type: String, default: '' }
})
defineEmits(['update:modelValue'])

// 页面只展示脱敏后的 JSON：移除内部抓取地址、存储键与 root 信息。
const safeData = computed(() => (props.data == null ? null : sanitizeForDisplay(props.data)))

async function copy() {
  const ok = await copyText(pretty(safeData.value))
  ElMessage[ok ? 'success' : 'error'](ok ? '已复制到剪贴板' : '复制失败')
}
</script>

<style scoped>
.drawer-kicker {
  font-size: 12px;
  color: #3b82f6;
}

.drawer-title {
  margin-top: 2px;
  font-size: 16px;
  font-weight: 600;
  color: #111827;
}

.drawer-tools {
  margin-bottom: 12px;
}
</style>
