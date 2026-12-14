<template>
  <Teleport to="body">
    <div v-if="open" class="evidence-overlay" @click.self="emit('close')">
      <section
        ref="panel"
        class="evidence-panel"
        role="dialog"
        aria-modal="true"
        aria-labelledby="evidence-panel-title"
        @keydown="handleKeydown"
      >
        <header class="panel-header">
          <div>
            <h2 id="evidence-panel-title">政策原文</h2>
            <p>本条回答引用的依据</p>
          </div>
          <button
            ref="closeButton"
            type="button"
            class="close-panel"
            aria-label="关闭来源面板"
            @click="emit('close')"
          >
            ×
          </button>
        </header>
        <nav
          v-if="sources.length > 1"
          class="source-tabs"
          aria-label="切换引用"
        >
          <button
            v-for="source in sources"
            :key="source.id"
            type="button"
            :aria-pressed="selectedId === source.id"
            @click="selectedId = source.id"
          >
            {{ source.number || source.id.slice(1) }}
          </button>
        </nav>
        <div class="panel-content">
          <EvidenceSources :sources="selectedSources" :prefix="prefix" />
        </div>
      </section>
    </div>
  </Teleport>
</template>

<script setup>
import { computed, nextTick, ref, watch } from 'vue'
import EvidenceSources from './EvidenceSources.vue'
const props = defineProps({
  open: Boolean,
  sources: { type: Array, default: () => [] },
  activeId: { type: String, default: '' },
  prefix: { type: String, required: true }
})
const emit = defineEmits(['close'])
const selectedId = ref('')
const panel = ref(null),
  closeButton = ref(null)
let previousFocus = null
const selectedSources = computed(() =>
  props.sources.filter((source) => source.id === selectedId.value)
)
watch(
  () => props.open,
  async (open) => {
    if (open) {
      previousFocus = document.activeElement
      selectedId.value = props.activeId || props.sources[0]?.id || ''
      await nextTick()
      closeButton.value?.focus()
    } else previousFocus?.focus?.()
  }
)
watch(
  () => props.activeId,
  (id) => {
    selectedId.value = id
  }
)
function handleKeydown(event) {
  if (event.key === 'Escape') {
    event.preventDefault()
    emit('close')
    return
  }
  if (event.key !== 'Tab') return
  const elements = [
    ...panel.value.querySelectorAll('button, a[href], summary')
  ].filter((element) => element.getClientRects().length)
  const first = elements[0],
    last = elements.at(-1)
  if (event.shiftKey && document.activeElement === first) {
    event.preventDefault()
    last?.focus()
  } else if (!event.shiftKey && document.activeElement === last) {
    event.preventDefault()
    first?.focus()
  }
}
</script>

<style scoped>
.evidence-overlay {
  position: fixed;
  inset: 0;
  z-index: 100;
  display: flex;
  justify-content: flex-end;
  background: rgb(20 35 28 / 18%);
}
.evidence-panel {
  width: min(480px, 100%);
  height: 100%;
  min-width: 0;
  display: flex;
  flex-direction: column;
  background: #fff;
  box-shadow: -8px 0 32px rgb(20 35 28 / 10%);
}
.panel-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 24px;
  border-bottom: 1px solid #e5e9f1;
}
h2 {
  margin: 0;
  font-size: 19px;
  color: #1e293b;
}
p {
  margin: 6px 0 0;
  color: #64748b;
  font-size: 12px;
}
.close-panel {
  display: grid;
  place-items: center;
  width: 28px;
  height: 28px;
  padding: 0;
  background: transparent;
  color: #64748b;
  border: 0;
  border-radius: 0;
  cursor: pointer;
  font-size: 22px;
  line-height: 1;
}
.close-panel:hover {
  color: #1e293b;
}
.source-tabs {
  display: flex;
  flex-wrap: wrap;
  gap: 7px;
  padding: 16px 24px 0;
}
.source-tabs button {
  width: 34px;
  height: 30px;
  background: #f8fafc;
  border: 1px solid #dbe2ea;
  border-radius: 6px;
  color: #475569;
  cursor: pointer;
}
.source-tabs button[aria-pressed='true'] {
  color: #fff;
  background: #2563eb;
  border-color: #2563eb;
}
.panel-content {
  flex: 1;
  overflow-y: auto;
  overscroll-behavior: contain;
  padding: 0 24px 24px;
}
button:focus-visible {
  outline: 2px solid #60a5fa;
  outline-offset: 3px;
}
.panel-content :deep(.source-excerpt) {
  max-height: none;
}
@media (max-width: 640px) {
  .evidence-overlay {
    align-items: flex-end;
  }
  .evidence-panel {
    width: 100%;
    height: min(78dvh, 760px);
    border-radius: 18px 18px 0 0;
  }
  .panel-header {
    padding: 18px 20px;
  }
  .panel-content {
    padding: 0 20px 20px;
  }
}
</style>
