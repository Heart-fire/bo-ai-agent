<template>
  <details class="research-progress" aria-label="政策查证进度">
    <summary class="research-heading">
      <span class="research-label">
        <ElIcon class="research-arrow" aria-hidden="true"><ArrowRight /></ElIcon>
        查证进度
      </span>
      <span class="research-status" role="status">{{ rounds.length }} 轮 · {{ statusText }}</span>
    </summary>
    <ol class="research-rounds">
      <li
        v-for="round in rounds"
        :key="round.number"
        class="research-round"
        :class="{ 'round-running': round.added === null && !closed }"
      >
        <div class="round-detail">
          <span class="round-label">{{ round.number === 1 ? '首轮检索' : `第 ${round.number} 轮补查` }}</span>
          <span v-if="round.query" class="round-query">{{ round.query }}</span>
        </div>
        <span class="round-result">
          {{ round.added === null
            ? (closed ? '未完成' : '正在检索')
            : (round.added ? `新增 ${round.added} 条证据片段` : '暂无新增证据') }}
        </span>
      </li>
    </ol>
  </details>
</template>

<script setup>
import { computed } from 'vue'
import { ElIcon } from 'element-plus'
import { ArrowRight } from '@element-plus/icons-vue'

const props = defineProps({
  steps: { type: Array, required: true },
  finished: Boolean,
  stopped: Boolean,
  failed: Boolean
})

const outcomeLabels = {
  REVIEW_COMPLETE: '查证已完成',
  LIMIT_REACHED: '已达查证上限',
  REPEATED_QUERY: '查证已结束 · 查询重复',
  PLAN_UNAVAILABLE: '已按现有证据整理',
  SEARCH_FAILED: '补查未完成'
}

const outcome = computed(() => props.steps.findLast((step) => step.stage === 'FINISHED'))
const closed = computed(() => !!outcome.value || props.finished || props.stopped || props.failed)
const rounds = computed(() => {
  const byNumber = new Map()
  for (const step of props.steps) {
    if (step.stage === 'FINISHED') continue
    const round = byNumber.get(step.round) || { number: step.round, query: '', added: null }
    if (step.query) round.query = step.query
    if (step.stage === 'ROUND_RESULT') round.added = step.added
    byNumber.set(step.round, round)
  }
  return [...byNumber.values()].sort((left, right) => left.number - right.number)
})

const statusText = computed(() => {
  if (outcome.value) return outcomeLabels[outcome.value.outcome] || '查证已结束'
  if (props.stopped) return '查证已停止'
  if (props.failed || props.finished) return '查证已中断'
  return rounds.value.at(-1)?.added === null ? '查证中' : '正在核对证据'
})
</script>

<style scoped>
.research-progress {
  min-width: 0;
  margin-bottom: 12px;
  border-bottom: 1px solid #e5ebf4;
  color: #244164;
}

.research-heading {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 4px 12px;
  width: fit-content;
  max-width: 100%;
  padding: 7px 5px 8px 0;
  border-radius: 5px;
  cursor: pointer;
  list-style: none;
}

.research-heading::-webkit-details-marker {
  display: none;
}

.research-label {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  color: #193456;
  font-size: 13px;
  font-weight: 650;
}

.research-heading:hover .research-label {
  color: #2563eb;
}

.research-progress[open] .research-arrow {
  transform: rotate(90deg);
}

.research-status,
.round-result {
  color: #435e7d;
  font-size: 12px;
}

.research-rounds {
  display: grid;
  gap: 7px;
  margin: 0;
  padding: 6px 10px 12px 5px;
  list-style: none;
}

.research-round {
  position: relative;
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  justify-content: space-between;
  gap: 2px 12px;
  padding-left: 15px;
}

.research-round::before {
  position: absolute;
  top: 6px;
  left: 0;
  width: 7px;
  height: 7px;
  border: 1px solid #7698ba;
  border-radius: 50%;
  background: #e6eff8;
  content: '';
}

.round-running::before {
  border-color: #386db4;
  background: #386db4;
  box-shadow: 0 0 0 3px #e0ebfb;
}

.round-detail {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: 1px 9px;
  min-width: 0;
  font-size: 12px;
}

.round-label {
  font-weight: 600;
}

.round-query {
  color: #49627f;
  overflow-wrap: anywhere;
}

.round-result {
  white-space: nowrap;
}
</style>
