<template>
  <div v-if="open" class="ad-drawer-mask" @click.self="$emit('close')">
    <aside class="ad-drawer" role="dialog" aria-modal="true" :aria-label="title">
      <header class="ad-drawer-head">
        <div>
          <span class="ad-drawer-kicker">JSON 详情</span>
          <h2>{{ title }}</h2>
          <p v-if="subtitle">{{ subtitle }}</p>
        </div>
        <div class="ad-drawer-actions">
          <button type="button" class="ad-btn" :disabled="!safeData" @click="copy">复制 JSON</button>
          <button type="button" class="ad-btn" @click="$emit('close')">关闭</button>
        </div>
      </header>
      <div class="ad-drawer-body">
        <div v-if="loading" class="ad-list-message" role="status">正在加载…</div>
        <p v-else-if="error" class="ad-error">{{ error }}</p>
        <pre v-else-if="safeData" class="ad-json-view">{{ pretty(safeData) }}</pre>
      </div>
    </aside>
  </div>
</template>

<script setup>
import { computed, ref } from 'vue'
import { copyText, pretty, sanitizeForDisplay } from './collector-utils'

const props = defineProps({
  open: Boolean,
  title: { type: String, default: '详情' },
  subtitle: { type: String, default: '' },
  data: { type: [Object, Array], default: null },
  loading: Boolean,
  error: { type: String, default: '' }
})
defineEmits(['close'])

const copied = ref(false)
// 页面只展示脱敏后的 JSON：移除内部抓取地址、存储键与 root 信息。
const safeData = computed(() => (props.data == null ? null : sanitizeForDisplay(props.data)))

async function copy() {
  const ok = await copyText(pretty(safeData.value))
  copied.value = ok
  if (!ok) window.alert('复制失败，请手动选择文本复制')
}
</script>
