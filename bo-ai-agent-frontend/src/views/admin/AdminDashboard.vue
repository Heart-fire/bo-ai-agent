<template>
  <div>
    <div class="ad-page-head">
      <div>
        <h1>概览</h1>
        <p>政策通知识资产、会话活跃度与 AI 运行表现</p>
      </div>
      <div class="ad-page-actions">
        <div class="ad-seg" role="group" aria-label="时间范围">
          <button
            type="button"
            :class="{ active: days === 7 }"
            @click="switchDays(7)"
          >
            近 7 天
          </button>
          <button
            type="button"
            :class="{ active: days === 30 }"
            @click="switchDays(30)"
          >
            近 30 天
          </button>
        </div>
      </div>
    </div>

    <section v-if="loading" class="ad-state">
      <h2>正在加载概览数据…</h2>
    </section>
    <section v-else-if="error" class="ad-state">
      <h2>加载失败</h2>
      <p>{{ error }}</p>
      <button type="button" class="ad-btn primary" @click="load">重试</button>
    </section>

    <template v-else-if="data">
      <div class="ad-stat-grid">
        <div v-for="card in statCards" :key="card.key" class="ad-stat-card">
          <div class="ad-stat-icon" :class="card.tone">
            <svg
              v-if="card.key === 'users'"
              viewBox="0 0 24 24"
              fill="none"
              stroke="currentColor"
              stroke-width="1.8"
              stroke-linecap="round"
              stroke-linejoin="round"
            >
              <circle cx="9" cy="8" r="3.5" />
              <path d="M2.5 20a6.5 6.5 0 0 1 13 0" />
              <path d="M16 5.5a3.5 3.5 0 0 1 0 6.8M17.5 14.2A6.5 6.5 0 0 1 21.5 20" />
            </svg>
            <svg
              v-else-if="card.key === 'conversations'"
              viewBox="0 0 24 24"
              fill="none"
              stroke="currentColor"
              stroke-width="1.8"
              stroke-linecap="round"
              stroke-linejoin="round"
            >
              <path d="M21 12a8 8 0 0 1-8 8H4l2-3.5A8 8 0 1 1 21 12z" />
            </svg>
            <svg
              v-else-if="card.key === 'messages'"
              viewBox="0 0 24 24"
              fill="none"
              stroke="currentColor"
              stroke-width="1.8"
              stroke-linecap="round"
              stroke-linejoin="round"
            >
              <path d="M4 5h16v11H8l-4 3z" />
              <path d="M8 9h8M8 12h5" />
            </svg>
            <svg
              v-else-if="card.key === 'chunks'"
              viewBox="0 0 24 24"
              fill="none"
              stroke="currentColor"
              stroke-width="1.8"
              stroke-linecap="round"
              stroke-linejoin="round"
            >
              <path d="M4 6h16M4 12h16M4 18h10" />
            </svg>
            <svg
              v-else-if="card.key === 'documents'"
              viewBox="0 0 24 24"
              fill="none"
              stroke="currentColor"
              stroke-width="1.8"
              stroke-linecap="round"
              stroke-linejoin="round"
            >
              <path d="M6 3h8l4 4v14H6z" />
              <path d="M14 3v4h4M9 12h6M9 16h4" />
            </svg>
            <svg
              v-else-if="card.key === 'embeddings'"
              viewBox="0 0 24 24"
              fill="none"
              stroke="currentColor"
              stroke-width="1.8"
              stroke-linecap="round"
              stroke-linejoin="round"
            >
              <circle cx="6" cy="6" r="2" />
              <circle cx="18" cy="8" r="2" />
              <circle cx="8" cy="18" r="2" />
              <path d="M8 6h8M7 8l1 8M17 10l-8 6" />
            </svg>
            <svg
              v-else-if="card.key === 'captures'"
              viewBox="0 0 24 24"
              fill="none"
              stroke="currentColor"
              stroke-width="1.8"
              stroke-linecap="round"
              stroke-linejoin="round"
            >
              <path d="M12 3v12m0 0 4-4m-4 4-4-4" />
              <path d="M4 17v2a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-2" />
            </svg>
            <svg
              v-else
              viewBox="0 0 24 24"
              fill="none"
              stroke="currentColor"
              stroke-width="1.8"
              stroke-linecap="round"
              stroke-linejoin="round"
            >
              <path d="M7 11v9H4a1 1 0 0 1-1-1v-7a1 1 0 0 1 1-1z" />
              <path d="M7 11l4-7a2 2 0 0 1 3 1.7V9h4.5a2 2 0 0 1 2 2.4l-1.4 6.8a2 2 0 0 1-2 1.8H7" />
            </svg>
          </div>
          <div class="ad-stat-body">
            <strong class="ad-stat-value">{{ formatNumber(card.value) }}</strong>
            <span class="ad-stat-label">{{ card.label }}</span>
            <span v-if="card.sub" class="ad-stat-sub">{{ card.sub }}</span>
          </div>
        </div>
      </div>

      <div class="ad-dash-grid">
        <div class="ad-col">
          <div class="ad-card">
            <div class="ad-card-head">
              <h2>流量趋势</h2>
              <div class="ad-seg" role="group" aria-label="趋势指标">
                <button
                  type="button"
                  :class="{ active: series === 'messages' }"
                  @click="series = 'messages'"
                >
                  消息
                </button>
                <button
                  type="button"
                  :class="{ active: series === 'conversations' }"
                  @click="series = 'conversations'"
                >
                  会话
                </button>
                <button
                  type="button"
                  :class="{ active: series === 'activeUsers' }"
                  @click="series = 'activeUsers'"
                >
                  活跃用户
                </button>
              </div>
            </div>
            <svg
              class="ad-trend-chart"
              viewBox="0 0 640 200"
              role="img"
              :aria-label="`近 ${days} 天${seriesLabel}趋势`"
            >
              <defs>
                <linearGradient id="adTrendFill" x1="0" y1="0" x2="0" y2="1">
                  <stop offset="0%" stop-color="#3b82f6" stop-opacity="0.24" />
                  <stop offset="100%" stop-color="#3b82f6" stop-opacity="0.02" />
                </linearGradient>
              </defs>
              <line
                v-for="line in chart.grid"
                :key="line.y"
                :x1="chart.padL"
                :x2="chart.W - chart.padR"
                :y1="line.y"
                :y2="line.y"
                stroke="#eef2f7"
                stroke-width="1"
              />
              <text
                v-for="line in chart.grid"
                :key="`label-${line.y}`"
                :x="chart.padL - 8"
                :y="line.y + 3"
                text-anchor="end"
              >
                {{ line.value }}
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
                stroke="#2563eb"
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
            <div class="ad-trend-legend">
              <span><i style="background: #2563eb"></i>{{ seriesLabel }}合计 {{ formatNumber(seriesTotal) }}</span>
              <span>近 {{ days }} 天</span>
            </div>
          </div>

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

        <div class="ad-col">
          <div class="ad-card">
            <div class="ad-card-head">
              <h2>AI 运行表现</h2>
              <span>累计</span>
            </div>
            <div class="ad-ring-wrap">
              <div class="ad-ring">
                <svg viewBox="0 0 108 108">
                  <circle
                    cx="54"
                    cy="54"
                    r="44"
                    fill="none"
                    stroke="#eef2f7"
                    stroke-width="10"
                  />
                  <circle
                    cx="54"
                    cy="54"
                    r="44"
                    fill="none"
                    :stroke="ringColor"
                    stroke-width="10"
                    stroke-linecap="round"
                    :stroke-dasharray="ringCircumference"
                    :stroke-dashoffset="ringOffset"
                  />
                </svg>
                <div class="ad-ring-center">
                  <strong :style="{ color: ringColor }">{{ successRateText }}</strong>
                  <small>成功率</small>
                </div>
              </div>
              <div class="ad-kv-list" style="flex: 1">
                <div class="ad-kv">
                  <span>运行总数</span>
                  <strong>{{ formatNumber(runs.total) }}</strong>
                </div>
                <div class="ad-kv">
                  <span>成功</span>
                  <strong class="green">{{ formatNumber(runs.completed) }}</strong>
                </div>
                <div class="ad-kv">
                  <span>失败 / 取消</span>
                  <strong class="red">
                    {{ formatNumber(runs.failed) }} / {{ formatNumber(runs.cancelled) }}
                  </strong>
                </div>
              </div>
            </div>
            <div class="ad-kv-list">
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
            <p class="ad-note">{{ runs.scopeNote || 'Redis 累计计数' }}</p>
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
                <span>已发布索引</span>
                <strong>{{ formatNumber(stats.indexedDocuments) }}</strong>
              </div>
              <div class="ad-kv">
                <span>收藏集</span>
                <strong>{{ formatNumber(stats.favoriteCollections) }}</strong>
              </div>
              <div class="ad-kv">
                <span>认证审计事件</span>
                <strong>{{ formatNumber(stats.authEvents) }}</strong>
              </div>
            </div>
          </div>
        </div>
      </div>
    </template>
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { getAdminDashboard } from '../../api'

const loading = ref(true)
const error = ref('')
const data = ref(null)
const days = ref(7)
const series = ref('messages')

const stats = computed(() => data.value?.stats || {})
const feedback = computed(() => data.value?.feedback || {})
const runs = computed(() => data.value?.runs || {})

const seriesLabel = computed(
  () =>
    ({
      messages: '消息数',
      conversations: '会话数',
      activeUsers: '活跃用户'
    })[series.value]
)

const seriesTotal = computed(() =>
  (data.value?.trends || []).reduce(
    (sum, row) => sum + Number(row[series.value] || 0),
    0
  )
)

const statCards = computed(() => [
  {
    key: 'users',
    label: '注册用户',
    value: stats.value.users,
    sub: `审计事件 ${formatNumber(stats.value.authEvents)}`,
    tone: ''
  },
  {
    key: 'conversations',
    label: '会话数',
    value: stats.value.conversations,
    sub: `收藏集 ${formatNumber(stats.value.favoriteCollections)}`,
    tone: 'purple'
  },
  {
    key: 'messages',
    label: '消息数',
    value: stats.value.messages,
    sub: `反馈 ${formatNumber(stats.value.feedback)}`,
    tone: 'amber'
  },
  {
    key: 'chunks',
    label: '知识片段',
    value: stats.value.chunks,
    sub: `向量 ${formatNumber(stats.value.embeddings)}`,
    tone: 'green'
  },
  {
    key: 'documents',
    label: '知识库文档',
    value: stats.value.documents,
    sub: `内容版本 ${formatNumber(stats.value.versions)}`,
    tone: ''
  },
  {
    key: 'embeddings',
    label: '向量数',
    value: stats.value.embeddings,
    sub: `已发布索引 ${formatNumber(stats.value.indexedDocuments)}`,
    tone: 'purple'
  },
  {
    key: 'captures',
    label: '采集快照',
    value: stats.value.captures,
    sub: `入库任务 ${formatNumber(stats.value.ingestTasks)}`,
    tone: 'amber'
  },
  {
    key: 'feedback',
    label: '回答反馈',
    value: stats.value.feedback,
    sub:
      feedback.value.positiveRate == null
        ? '暂无好评率'
        : `好评率 ${feedback.value.positiveRate}%`,
    tone: 'green'
  }
])

const chart = computed(() => {
  const rows = data.value?.trends || []
  const key = series.value
  const W = 640
  const H = 200
  const padL = 38
  const padR = 14
  const padT = 14
  const padB = 26
  const innerW = W - padL - padR
  const innerH = H - padT - padB
  const values = rows.map((row) => Number(row[key] || 0))
  const maxValue = Math.max(1, ...values)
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
  const gridValues = maxValue >= 2 ? [maxValue, Math.round(maxValue / 2), 0] : [maxValue, 0]
  const grid = gridValues.map((value) => ({
    value,
    y: y(value)
  }))
  const xLabels = []
  if (rows.length) {
    const indexes = [0]
    if (rows.length > 2) indexes.push(Math.floor((rows.length - 1) / 2))
    if (rows.length > 1) indexes.push(rows.length - 1)
    for (const index of [...new Set(indexes)]) {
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

const ringCircumference = 2 * Math.PI * 44
const successRateText = computed(() =>
  runs.value.successRate == null ? '—' : `${runs.value.successRate}%`
)
const ringColor = computed(() => {
  const rate = runs.value.successRate
  if (rate == null) return '#94a3b8'
  if (rate >= 90) return '#16a34a'
  if (rate >= 70) return '#d97706'
  return '#dc2626'
})
const ringOffset = computed(() => {
  const rate = Number(runs.value.successRate || 0)
  return ringCircumference * (1 - Math.max(0, Math.min(100, rate)) / 100)
})

function sumCounts(list) {
  return (list || []).reduce((sum, item) => sum + Number(item.count || 0), 0)
}

function percent(count, total) {
  if (!total) return '0%'
  return `${Math.max(2, Math.round((Number(count || 0) / total) * 100))}%`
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

async function load() {
  loading.value = true
  error.value = ''
  try {
    data.value = await getAdminDashboard(days.value)
  } catch (err) {
    error.value = err?.response?.data?.message || '概览数据加载失败'
  } finally {
    loading.value = false
  }
}

function switchDays(value) {
  if (days.value === value) return
  days.value = value
  load()
}

onMounted(load)
</script>
