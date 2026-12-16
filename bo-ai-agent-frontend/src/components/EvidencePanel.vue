<template>
  <Teleport to="body">
    <Transition name="evidence-drawer">
      <div v-if="open" class="evidence-overlay" @click.self="emit('close')">
        <section
          ref="panel"
          class="evidence-panel"
          role="dialog"
          aria-modal="true"
          aria-labelledby="evidence-panel-title"
          tabindex="-1"
          @keydown="handleKeydown"
        >
          <header class="panel-header">
            <div class="panel-heading">
              <h2 id="evidence-panel-title">政策原文</h2>
              <p>
                本条回答引用的 {{ sources.length }} 条依据
              </p>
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
            <span class="tabs-label">引用来源</span>
            <div class="tabs-list">
              <button
                v-for="source in sources"
                :key="source.id"
                type="button"
                :aria-pressed="selectedId === source.id"
                @click="selectedId = source.id"
              >
                {{ source.number || source.id.slice(1) }}
              </button>
            </div>
          </nav>
          <div class="panel-content">
            <EvidenceSources
              :sources="selectedSources"
              :prefix="prefix"
              :show-heading="false"
            />
          </div>
        </section>
      </div>
    </Transition>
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
const panel = ref(null)
const closeButton = ref(null)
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
      panel.value?.focus()
    } else previousFocus?.focus?.()
  }
)
watch(
  () => props.activeId,
  (id) => {
    if (id) selectedId.value = id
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
  const first = elements[0]
  const last = elements.at(-1)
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
.evidence-drawer-enter-active,
.evidence-drawer-leave-active {
  transition: opacity 180ms ease;
}
.evidence-drawer-enter-active .evidence-panel,
.evidence-drawer-leave-active .evidence-panel {
  transition: translate 180ms cubic-bezier(0.22, 1, 0.36, 1);
}
.evidence-drawer-enter-from,
.evidence-drawer-leave-to {
  opacity: 0;
}
.evidence-drawer-enter-from .evidence-panel,
.evidence-drawer-leave-to .evidence-panel {
  translate: 18px 0;
}
.evidence-drawer-leave-active {
  pointer-events: none;
}
.evidence-overlay {
  position: fixed;
  inset: 0;
  z-index: 100;
  display: flex;
  justify-content: flex-end;
  background: rgb(15 23 42 / 24%);
  backdrop-filter: blur(2px);
}
.evidence-panel {
  width: min(500px, 100%);
  height: 100%;
  min-width: 0;
  display: flex;
  flex-direction: column;
  background: #fff;
  box-shadow: -12px 0 40px #0f172a1f;
  outline: none;
}
.panel-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  padding: 20px 24px 16px;
  border-bottom: 1px solid #eef2f7;
}
.panel-heading {
  min-width: 0;
}
h2 {
  margin: 0;
  font-size: 18px;
  font-weight: 650;
  line-height: 1.4;
  color: #1e293b;
}
p {
  margin: 4px 0 0;
  color: #64748b;
  font-size: 12px;
  line-height: 1.6;
}
.close-panel {
  display: grid;
  place-items: center;
  flex-shrink: 0;
  width: 30px;
  height: 30px;
  padding: 0;
  background: transparent;
  color: #64748b;
  border: 0;
  border-radius: 6px;
  cursor: pointer;
  font-size: 22px;
  line-height: 1;
  transition: color 0.15s;
}
.close-panel:hover {
  color: #1e293b;
}
.source-tabs {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 12px 24px 0;
}
.tabs-label {
  flex-shrink: 0;
  font-size: 11px;
  color: #94a3b8;
}
.tabs-list {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  min-width: 0;
}
.source-tabs button {
  min-width: 34px;
  height: 30px;
  padding: 0 10px;
  background: #f8fafc;
  border: 1px solid #e2e8f0;
  border-radius: 8px;
  color: #475569;
  font-size: 12px;
  font-weight: 500;
  line-height: 1;
  cursor: pointer;
  transition:
    border-color 0.15s,
    color 0.15s,
    background 0.15s;
}
.source-tabs button:hover {
  border-color: #93b4f5;
  color: #2563eb;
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
  padding: 16px 24px 28px;
}
.panel-content :deep(.evidence-sources) {
  margin-top: 0;
}
.panel-content :deep(.source-excerpt) {
  max-height: none;
}
button:focus-visible {
  outline: 2px solid #60a5fa;
  outline-offset: 2px;
}
@media (max-width: 640px) {
  .evidence-overlay {
    align-items: flex-end;
  }
  .evidence-panel {
    width: 100%;
    height: min(80dvh, 760px);
    border-radius: 18px 18px 0 0;
  }
  .panel-header {
    padding: 16px 18px 14px;
  }
  .source-tabs {
    padding: 12px 18px 0;
  }
  .panel-content {
    padding: 14px 18px 22px;
  }
}
</style>
