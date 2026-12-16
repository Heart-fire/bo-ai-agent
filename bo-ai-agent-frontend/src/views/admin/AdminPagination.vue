<template>
  <div class="ad-list-footer">
    <span>共 {{ total.toLocaleString('zh-CN') }} {{ unit }}</span>
    <nav v-if="total" class="ad-pagination" aria-label="列表分页">
      <button type="button" class="ad-btn" :disabled="busy || page <= 1" @click="$emit('change', page - 1)">
        上一页
      </button>
      <span aria-live="polite">{{ page }} / {{ pages }}</span>
      <button type="button" class="ad-btn" :disabled="busy || page >= pages" @click="$emit('change', page + 1)">
        下一页
      </button>
    </nav>
  </div>
</template>

<script setup>
import { computed } from 'vue'

const props = defineProps({
  page: { type: Number, required: true },
  size: { type: Number, required: true },
  total: { type: Number, required: true },
  unit: { type: String, default: '条' },
  busy: Boolean
})
defineEmits(['change'])
const pages = computed(() => Math.max(1, Math.ceil(props.total / props.size)))
</script>
