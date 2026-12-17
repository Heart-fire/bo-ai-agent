<template>
  <div>
    <h1 v-if="!data" class="ad-dashboard-title">概览</h1>
    <section v-if="!data && loading" class="ad-state">
      <h2>正在加载概览数据…</h2>
    </section>
    <section v-else-if="!data && error" class="ad-state">
      <h2>加载失败</h2>
      <p>{{ error }}</p>
      <button type="button" class="ad-btn primary" @click="load()">重试</button>
    </section>

    <template v-else-if="data">
      <div class="ad-dash-grid">
        <div class="ad-col">
          <AdminPolicySummary :stats="stats" />

          <section class="ad-card ad-trend-panel" aria-labelledby="ad-trend-heading" :aria-busy="loading">
            <div class="ad-card-head">
              <h2 id="ad-trend-heading">流量趋势</h2>
              <div class="ad-seg" role="group" aria-label="趋势时间范围">
                <button
                  v-for="range in [7, 30]"
                  :key="range"
                  type="button"
                  :class="{ active: days === range }"
                  :aria-pressed="days === range"
                  :disabled="loading"
                  @click="switchDays(range)"
                >
                  近 {{ range }} 天
                </button>
              </div>
            </div>
            <p v-if="error" class="ad-error" role="alert">{{ error }}</p>
            <div class="ad-trend-controls">
              <div class="ad-seg" role="group" aria-label="趋势指标">
                <button
                  v-for="item in trendSeries"
                  :key="item.key"
                  type="button"
                  :class="{ active: series === item.key }"
                  :aria-pressed="series === item.key"
                  @click="series = item.key"
                >
                  {{ item.label }}
                </button>
              </div>
              <div class="ad-trend-total">{{ selectedSeries.countLabel }} <strong>{{ formatNumber(seriesTotal) }}</strong></div>
            </div>
            <svg
              class="ad-trend-chart"
              :viewBox="`0 0 ${chart.W} ${chart.H}`"
              role="img"
              :aria-label="`近 ${days} 天${selectedSeries.label}趋势`"
            >
              <defs>
                <linearGradient id="adTrendFill" x2="0%" y2="100%">
                  <stop stop-color="#165dff" stop-opacity="0.16" />
                  <stop offset="100%" stop-color="#165dff" stop-opacity="0.015" />
                </linearGradient>
                <linearGradient id="adTrendStroke">
                  <stop stop-color="#0e9ce5" />
                  <stop offset="100%" stop-color="#165dff" />
                </linearGradient>
              </defs>
              <line
                v-for="line in chart.grid"
                :key="line.y"
                :x1="chart.padL"
                :x2="chart.W - chart.padR"
                :y1="line.y"
                :y2="line.y"
                stroke="#dce2ea"
                stroke-width="1"
                stroke-dasharray="4 4"
              />
              <text
                v-for="line in chart.grid"
                :key="`label-${line.y}`"
                :x="chart.padL - 8"
                :y="line.y + 3"
                text-anchor="end"
              >
                {{ formatNumber(line.value) }}
              </text>
              <path
                v-if="chart.area"
                :d="chart.area"
                fill="url(#adTrendFill)"
              />
              <path
                v-if="chart.line"
                :d="chart.line"
                fill="none"
                stroke="url(#adTrendStroke)"
                stroke-width="2.2"
                stroke-linecap="round"
                stroke-linejoin="round"
              />
              <circle
                v-for="point in chart.points"
                :key="point.date"
                :cx="point.x"
                :cy="point.y"
                r="2.6"
                fill="#fff"
                stroke="#2563eb"
                stroke-width="1.8"
              >
                <title>{{ point.date }}：{{ point.value }}</title>
              </circle>
              <text
                v-for="label in chart.xLabels"
                :key="label.text"
                :x="label.x"
                :y="chart.H - 4"
                :text-anchor="label.anchor"
              >
                {{ label.text }}
              </text>
            </svg>
          </section>

          <div class="ad-two-col">
            <div class="ad-card">
              <div class="ad-card-head">
                <h2>模型调用分布</h2>
                <span>累计</span>
              </div>
              <div v-if="runs.models?.length" class="ad-meter-list">
                <div
                  v-for="item in runs.models"
                  :key="item.name"
                  class="ad-meter-row"
                >
                  <div class="ad-meter-head">
                    <span>{{ item.name }}</span>
                    <strong>{{ formatNumber(item.count) }}</strong>
                  </div>
                  <div class="ad-meter-track">
                    <div
                      class="ad-meter-fill"
                      :style="{ width: percent(item.count, sumCounts(runs.models)) }"
                    ></div>
                  </div>
                </div>
              </div>
              <p v-else class="ad-note">暂无模型调用记录</p>
            </div>
            <div class="ad-card">
              <div class="ad-card-head">
                <h2>对话模式分布</h2>
                <span>累计</span>
              </div>
              <div v-if="runs.modes?.length" class="ad-meter-list">
                <div
                  v-for="item in runs.modes"
                  :key="item.name"
                  class="ad-meter-row"
                >
                  <div class="ad-meter-head">
                    <span>{{ modeLabel(item.name) }}</span>
                    <strong>{{ formatNumber(item.count) }}</strong>
                  </div>
                  <div class="ad-meter-track">
                    <div
                      class="ad-meter-fill green"
                      :style="{ width: percent(item.count, sumCounts(runs.modes)) }"
                    ></div>
                  </div>
                </div>
              </div>
              <p v-else class="ad-note">暂无对话模式记录</p>
            </div>
          </div>
        </div>

        <aside class="ad-col" aria-label="快捷入口与运行信息">
          <section class="ad-card" aria-labelledby="ad-shortcuts-heading">
            <div class="ad-card-head">
              <h2 id="ad-shortcuts-heading">快捷入口</h2>
            </div>
            <div class="ad-shortcuts">
              <RouterLink v-for="item in shortcuts" :key="item.to" :to="item.to">
                <span><AdminIcon :name="item.icon" /></span>
                {{ item.label }}
              </RouterLink>
            </div>
          </section>

          <div class="ad-card">
            <div class="ad-card-head">
              <h2>AI 运行表现</h2>
              <span>累计运行</span>
            </div>
            <p v-if="runs.metricsAvailable === false" class="ad-run-empty" role="status">暂时无法读取运行指标</p>
            <template v-else>
              <div class="ad-run-head">
                <div><span>成功率</span><strong>{{ successRateText }}</strong></div>
                <div><span>已记录运行</span><strong>{{ formatNumber(runTotal) }}<small> 次</small></strong></div>
              </div>
              <div v-if="runTotal" class="ad-run-track" aria-hidden="true">
                <div
                  v-for="item in runStatuses"
                  :key="item.key"
                  :data-tone="item.tone"
                  :style="{ width: `${item.count / runTotal * 100}%` }"
                ></div>
              </div>
              <p v-else class="ad-run-empty">暂无运行记录</p>
              <dl v-if="runTotal" class="ad-run-legend" aria-label="运行结果分布">
                <div v-for="item in runStatuses" :key="item.key">
                  <dt><span class="ad-status" :data-tone="item.tone">{{ item.label }}</span></dt>
                  <dd>{{ formatNumber(item.count) }}</dd>
                </div>
              </dl>
            </template>
            <div v-if="runs.metricsAvailable !== false" class="ad-kv-list">
              <div class="ad-kv">
                <span>平均耗时</span>
                <strong>{{ formatDuration(runs.avgDurationMs) }}</strong>
              </div>
              <div class="ad-kv">
                <span>被拒绝请求</span>
                <strong>{{ formatNumber(runs.rejected) }}</strong>
              </div>
              <div class="ad-kv">
                <span>输出字符总数</span>
                <strong>{{ formatNumber(runs.outputChars) }}</strong>
              </div>
            </div>
          </div>

          <div class="ad-card">
            <div class="ad-card-head">
              <h2>用户反馈</h2>
              <span>累计</span>
            </div>
            <div class="ad-kv-list">
              <div class="ad-kv">
                <span>反馈总数</span>
                <strong>{{ formatNumber(feedback.total) }}</strong>
              </div>
              <div class="ad-kv">
                <span>好评 / 差评</span>
                <strong>
                  <span class="ad-success">{{ formatNumber(feedback.up) }}</span>
                  /
                  <span class="ad-error">{{ formatNumber(feedback.down) }}</span>
                </strong>
              </div>
              <div class="ad-kv">
                <span>好评率</span>
                <strong>{{ feedback.positiveRate == null ? '—' : `${feedback.positiveRate}%` }}</strong>
              </div>
            </div>
            <div class="ad-meter-track" style="margin-top: 12px">
              <div
                class="ad-meter-fill green"
                :style="{ width: `${feedback.positiveRate || 0}%` }"
              ></div>
            </div>
          </div>

          <div class="ad-card">
            <div class="ad-card-head">
              <h2>数据资产</h2>
              <span>当前</span>
            </div>
            <div class="ad-kv-list">
              <div class="ad-kv">
                <span>内容版本</span>
                <strong>{{ formatNumber(stats.versions) }}</strong>
              </div>
              <div class="ad-kv">
                <span>知识片段 / 向量</span>
                <strong>{{ formatNumber(stats.chunks) }} / {{ formatNumber(stats.embeddings) }}</strong>
              </div>
            </div>
          </div>
        </aside>
      </div>
    </template>
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { getAdminDashboard } from '../../api'
import AdminIcon from './AdminIcon.vue'
import AdminPolicySummary from './AdminPolicySummary.vue'

const loading = ref(true)
const error = ref('')
const data = ref(null)
const days = ref(7)
const series = ref('messages')

const stats = computed(() => data.value?.stats || {})
const feedback = computed(() => data.value?.feedback || {})
const runs = computed(() => data.value?.runs || {})

const trendSeries = [
  { key: 'messages', label: '消息', countLabel: '消息总数' },
  { key: 'conversations', label: '会话', countLabel: '会话总数' },
  { key: 'activeUsers', label: '活跃用户', countLabel: '活跃用户人次' }
]
const selectedSeries = computed(() => trendSeries.find((item) => item.key === series.value))

const shortcuts = [
  { label: '知识库', icon: 'knowledge', to: '/admin/knowledge' },
  { label: '数据源管理', icon: 'sources', to: '/admin/resources' },
  { label: '政策更新', icon: 'updates', to: '/admin/updates' },
  { label: '对象存储', icon: 'storage', to: '/admin/storage' },
  { label: '用户与审计', icon: 'users', to: '/admin/users' },
  { label: '运行与模型', icon: 'runs', to: '/admin/runs' }
]

const seriesTotal = computed(() =>
  (data.value?.trends || []).reduce(
    (sum, row) => sum + Number(row[series.value] || 0),
    0
  )
)

const chart = computed(() => {
  const rows = data.value?.trends || []
  const key = series.value
  const W = 640
  const H = 238
  const padL = 49
  const padR = 14
  const padT = 14
  const padB = 26
  const innerW = W - padL - padR
  const innerH = H - padT - padB
  const values = rows.map((row) => Number(row[key] || 0))
  const peak = Math.max(1, ...values)
  const targetStep = peak / 4
  const magnitude = 10 ** Math.floor(Math.log10(targetStep))
  const multiplier = [1, 2, 5, 10].find((value) => value * magnitude >= targetStep)
  const step = Math.max(1, multiplier * magnitude)
  const maxValue = Math.ceil(peak / step) * step
  const x = (index) =>
    padL + (rows.length <= 1 ? innerW / 2 : (innerW * index) / (rows.length - 1))
  const y = (value) => padT + innerH - (value / maxValue) * innerH
  const points = rows.map((row, index) => ({
    x: x(index),
    y: y(Number(row[key] || 0)),
    value: Number(row[key] || 0),
    date: row.date
  }))
  const line = points
    .map((point, index) => `${index ? 'L' : 'M'}${point.x.toFixed(1)},${point.y.toFixed(1)}`)
    .join(' ')
  const baseline = padT + innerH
  const area = points.length
    ? `${line} L${points[points.length - 1].x.toFixed(1)},${baseline} L${points[0].x.toFixed(1)},${baseline} Z`
    : ''
  const grid = Array.from({ length: maxValue / step + 1 }, (_, index) => {
    const value = index * step
    return { value, y: y(value) }
  })
  const xLabels = []
  if (rows.length) {
    const last = rows.length - 1
    const labelCount = Math.min(rows.length, 5)
    for (let tick = 0; tick < labelCount; tick += 1) {
      const index = Math.round((tick * last) / Math.max(1, labelCount - 1))
      xLabels.push({
        x: x(index),
        text: rows[index].date.slice(5),
        anchor:
          index === 0 ? 'start' : index === rows.length - 1 ? 'end' : 'middle'
      })
    }
  }
  return { W, H, padL, padR, points, line, area, grid, xLabels }
})

const runStatuses = computed(() => {
  const labels = [
    { key: 'COMPLETED', label: '成功', tone: 'green', count: Number(runs.value.completed || 0) },
    { key: 'FAILED', label: '失败', tone: 'red', count: Number(runs.value.failed || 0) },
    { key: 'TIMED_OUT', label: '超时', tone: 'amber', count: 0 },
    { key: 'CANCELLED', label: '取消', tone: 'slate', count: Number(runs.value.cancelled || 0) }
  ]
  const counts = new Map((runs.value.statuses || []).map(({ name, count }) => [name, Number(count || 0)]))
  for (const item of labels) {
    if (counts.has(item.key)) item.count = counts.get(item.key)
    counts.delete(item.key)
  }
  const other = Math.max(
    [...counts.values()].reduce((total, count) => total + count, 0),
    Number(runs.value.total || 0) - sumCounts(labels)
  )
  if (other > 0) labels.push({ key: 'OTHER', label: '其他', tone: 'blue', count: other })
  return labels
})
const runTotal = computed(() => sumCounts(runStatuses.value))
const successRateText = computed(() => {
  if (!runTotal.value) return '—'
  return new Intl.NumberFormat('zh-CN', { style: 'percent', maximumFractionDigits: 1 })
    .format(runStatuses.value[0].count / runTotal.value)
})

function sumCounts(list) {
  return (list || []).reduce((sum, item) => sum + Number(item.count || 0), 0)
}

function percent(count, total) {
  if (!total) return '0%'
  return `${(Number(count || 0) / total) * 100}%`
}

function formatNumber(value) {
  return Number(value || 0).toLocaleString('zh-CN')
}

function formatDuration(ms) {
  if (ms == null) return '—'
  const value = Number(ms)
  if (value < 1000) return `${Math.round(value)} ms`
  return `${(value / 1000).toFixed(2)} s`
}

function modeLabel(name) {
  return (
    {
      qa: '政策问答',
      research: '深度分析',
      writing: '公文写作'
    }[name] || name
  )
}

async function load(range = days.value) {
  loading.value = true
  error.value = ''
  try {
    data.value = await getAdminDashboard(range)
    days.value = range
  } catch (err) {
    error.value = err?.response?.data?.message || '概览数据加载失败'
  } finally {
    loading.value = false
  }
}

function switchDays(value) {
  if (days.value !== value && !loading.value) load(value)
}

onMounted(() => load())
</script>
