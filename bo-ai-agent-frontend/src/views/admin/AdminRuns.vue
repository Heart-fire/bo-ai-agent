<template>
  <div>
    <div class="ad-page-head">
      <div>
        <h1>运行与模型</h1>
        <p>对话运行指标、模型与模式分布、向量模型配置与入库任务</p>
      </div>
    </div>

    <section v-if="loading" class="ad-state">
      <h2>正在加载运行指标…</h2>
    </section>
    <section v-else-if="error" class="ad-state">
      <h2>加载失败</h2>
      <p>{{ error }}</p>
      <button type="button" class="ad-btn primary" @click="load">重试</button>
    </section>

    <template v-else-if="data">
      <div class="ad-stat-grid">
        <div class="ad-stat-card">
          <div class="ad-stat-icon">
            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
              <path d="M3 12h4l2.5-6 5 12 2.5-6h4" />
            </svg>
          </div>
          <div class="ad-stat-body">
            <strong class="ad-stat-value">{{ formatNumber(runs.total) }}</strong>
            <span class="ad-stat-label">运行总数</span>
            <span class="ad-stat-sub">被拒绝 {{ formatNumber(runs.rejected) }}</span>
          </div>
        </div>
        <div class="ad-stat-card">
          <div class="ad-stat-icon green">
            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
              <path d="M20 6 9 17l-5-5" />
            </svg>
          </div>
          <div class="ad-stat-body">
            <strong class="ad-stat-value">{{ successRateText }}</strong>
            <span class="ad-stat-label">成功率</span>
            <span class="ad-stat-sub">成功 {{ formatNumber(runs.completed) }}</span>
          </div>
        </div>
        <div class="ad-stat-card">
          <div class="ad-stat-icon amber">
            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
              <circle cx="12" cy="12" r="9" />
              <path d="M12 7v5l3 2" />
            </svg>
          </div>
          <div class="ad-stat-body">
            <strong class="ad-stat-value">{{ formatDuration(runs.avgDurationMs) }}</strong>
            <span class="ad-stat-label">平均耗时</span>
            <span class="ad-stat-sub">按全部运行计算</span>
          </div>
        </div>
        <div class="ad-stat-card">
          <div class="ad-stat-icon purple">
            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
              <path d="M4 6h16M4 12h16M4 18h10" />
            </svg>
          </div>
          <div class="ad-stat-body">
            <strong class="ad-stat-value">{{ formatNumber(runs.outputChars) }}</strong>
            <span class="ad-stat-label">输出字符总数</span>
            <span class="ad-stat-sub">累计生成字符</span>
          </div>
        </div>
      </div>

      <p class="ad-note" style="margin: -4px 0 16px">
        {{ runs.scopeNote || 'Redis 累计计数' }}
        <template v-if="runs.collectedAt">
          · 采集时间 {{ formatDate(runs.collectedAt) }}
        </template>
      </p>

      <div class="ad-card ad-section">
        <div class="ad-card-head">
          <h2>附件解析进度</h2>
          <span>{{ progressUpdatedText }}</span>
        </div>
        <div class="ad-progress">
          <div class="ad-progress-block">
            <div class="ad-progress-title">解析任务状态（合计 {{ formatNumber(progress.taskTotal || 0) }}）</div>
            <div class="ad-progress-tags">
              <span
                v-for="(count, status) in taskCounts"
                :key="status"
                class="ad-badge"
                :class="taskTone(status)"
              >{{ status }} {{ formatNumber(count) }}</span>
            </div>
          </div>
          <div class="ad-progress-block">
            <div class="ad-progress-title">附件状态（合计 {{ formatNumber(progress.attachmentTotal || 0) }}）</div>
            <div class="ad-progress-tags">
              <span
                v-for="(count, status) in attachmentCounts"
                :key="status"
                class="ad-badge"
                :class="attachmentTone(status)"
              >{{ status }} {{ formatNumber(count) }}</span>
            </div>
          </div>
        </div>
        <div class="ad-table-wrap">
          <table class="ad-table">
            <thead>
              <tr>
                <th>批次</th>
                <th class="num">附件总数</th>
                <th class="num">INDEXED</th>
                <th class="num">NEEDS_EXTERNAL_PARSE</th>
                <th class="num">PENDING</th>
                <th class="num">FAILED</th>
                <th>解析任务状态</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="batch in progressBatches" :key="batch.batchId">
                <td><code>{{ batch.batchId }}</code></td>
                <td class="num">{{ formatNumber(batch.total) }}</td>
                <td class="num">{{ formatNumber(batch.INDEXED) }}</td>
                <td class="num">{{ formatNumber(batch.NEEDS_EXTERNAL_PARSE) }}</td>
                <td class="num">{{ formatNumber(batch.PENDING) }}</td>
                <td class="num">{{ formatNumber(batch.FAILED) }}</td>
                <td>
                  <span
                    v-for="(count, status) in batch.taskStatus || {}"
                    :key="status"
                    class="ad-badge"
                    :class="taskTone(status)"
                    style="margin-right: 4px"
                  >{{ status }} {{ count }}</span>
                  <span v-if="!batch.taskStatus || !Object.keys(batch.taskStatus).length" class="ad-note">—</span>
                </td>
              </tr>
              <tr v-if="!progressBatches.length">
                <td colspan="7" class="ad-empty">暂无附件解析记录</td>
              </tr>
            </tbody>
          </table>
        </div>
      </div>

      <div class="ad-two-col ad-section">
        <div class="ad-card">
          <div class="ad-card-head">
            <h2>模型调用分布</h2>
            <span>累计</span>
          </div>
          <div v-if="runs.models?.length" class="ad-meter-list">
            <div v-for="item in runs.models" :key="item.name" class="ad-meter-row">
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
            <h2>运行状态分布</h2>
            <span>累计</span>
          </div>
          <div v-if="runs.statuses?.length" class="ad-meter-list">
            <div v-for="item in runs.statuses" :key="item.name" class="ad-meter-row">
              <div class="ad-meter-head">
                <span>{{ item.name }}</span>
                <strong>{{ formatNumber(item.count) }}</strong>
              </div>
              <div class="ad-meter-track">
                <div
                  class="ad-meter-fill"
                  :class="statusTone(item.name)"
                  :style="{ width: percent(item.count, sumCounts(runs.statuses)) }"
                ></div>
              </div>
            </div>
          </div>
          <p v-else class="ad-note">暂无运行状态记录</p>
        </div>
      </div>

      <div class="ad-two-col ad-section">
        <div class="ad-card">
          <div class="ad-card-head">
            <h2>对话模式分布</h2>
            <span>累计</span>
          </div>
          <div v-if="runs.modes?.length" class="ad-meter-list">
            <div v-for="item in runs.modes" :key="item.name" class="ad-meter-row">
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

        <div class="ad-card">
          <div class="ad-card-head">
            <h2>写作文种分布</h2>
            <span>累计</span>
          </div>
          <div v-if="runs.writingTypes?.length" class="ad-meter-list">
            <div
              v-for="item in runs.writingTypes"
              :key="item.name"
              class="ad-meter-row"
            >
              <div class="ad-meter-head">
                <span>{{ item.name }}</span>
                <strong>{{ formatNumber(item.count) }}</strong>
              </div>
              <div class="ad-meter-track">
                <div
                  class="ad-meter-fill amber"
                  :style="{ width: percent(item.count, sumCounts(runs.writingTypes)) }"
                ></div>
              </div>
            </div>
          </div>
          <p v-else class="ad-note">暂无写作文种调用记录</p>
          <template v-if="runs.endpoints?.length">
            <div class="ad-card-head" style="margin: 18px 0 10px">
              <h2>接入端点</h2>
              <span>累计</span>
            </div>
            <div class="ad-kv-list">
              <div v-for="item in runs.endpoints" :key="item.name" class="ad-kv">
                <span><code>{{ item.name }}</code></span>
                <strong>{{ formatNumber(item.count) }}</strong>
              </div>
            </div>
          </template>
        </div>
      </div>

      <div class="ad-card ad-section">
        <div class="ad-card-head">
          <h2>向量模型配置</h2>
          <span>{{ data.embeddingProfiles?.length || 0 }} 个 profile</span>
        </div>
        <div class="ad-table-wrap">
          <table class="ad-table">
            <thead>
              <tr>
                <th>Profile</th>
                <th>Provider</th>
                <th>模型</th>
                <th>Revision</th>
                <th class="num">维度</th>
              </tr>
            </thead>
            <tbody>
              <tr
                v-for="profile in data.embeddingProfiles || []"
                :key="profile.id"
              >
                <td><code>{{ profile.id }}</code></td>
                <td>{{ profile.provider }}</td>
                <td><code>{{ profile.model }}</code></td>
                <td>{{ profile.revision }}</td>
                <td class="num">{{ profile.dimensions }}</td>
              </tr>
              <tr v-if="!(data.embeddingProfiles || []).length">
                <td colspan="5" class="ad-empty">暂无向量模型配置</td>
              </tr>
            </tbody>
          </table>
        </div>
      </div>

      <div class="ad-card">
        <div class="ad-card-head">
          <h2>最近入库任务</h2>
          <span>最近 {{ data.ingestTasks?.length || 0 }} 条</span>
        </div>
        <div class="ad-table-wrap">
          <table class="ad-table">
            <thead>
              <tr>
                <th>任务类型</th>
                <th>操作键</th>
                <th>状态</th>
                <th class="num">尝试</th>
                <th>最后错误码</th>
                <th>创建时间</th>
                <th>更新时间</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="task in data.ingestTasks || []" :key="task.id">
                <td><code>{{ task.taskType }}</code></td>
                <td><code>{{ task.operationKey }}</code></td>
                <td>
                  <span class="ad-badge" :class="taskTone(task.status)">{{
                    task.status
                  }}</span>
                </td>
                <td class="num">{{ task.attempts }} / {{ task.maxAttempts }}</td>
                <td>{{ task.lastErrorCode || '—' }}</td>
                <td>{{ formatDate(task.createdAt) }}</td>
                <td>{{ formatDate(task.updatedAt) }}</td>
              </tr>
              <tr v-if="!(data.ingestTasks || []).length">
                <td colspan="7" class="ad-empty">暂无入库任务</td>
              </tr>
            </tbody>
          </table>
        </div>
      </div>
    </template>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { getAdminRuns } from '../../api'

const loading = ref(true)
const error = ref('')
const data = ref(null)
const runs = computed(() => data.value?.runs || {})
const progress = computed(() => data.value?.attachmentProgress || {})
const taskCounts = computed(() => progress.value.tasks || {})
const attachmentCounts = computed(() => progress.value.attachments || {})
const progressBatches = computed(() => progress.value.batches || [])
const updatedAt = ref(null)
const progressUpdatedText = computed(() =>
  updatedAt.value
    ? `每 4 秒自动刷新 · 最近更新 ${updatedAt.value.toLocaleTimeString('zh-CN', { hour12: false })}`
    : '每 4 秒自动刷新'
)
let refreshTimer = null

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

function formatDate(value) {
  if (!value) return '—'
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? value : date.toLocaleString('zh-CN')
}

function modeLabel(name) {
  return (
    { qa: '政策问答', research: '深度分析', writing: '公文写作' }[name] || name
  )
}

function statusTone(name) {
  if (name === 'COMPLETED') return 'green'
  if (name === 'FAILED') return 'amber'
  return ''
}

function taskTone(status) {
  if (status === 'SUCCEEDED') return 'green'
  if (status === 'FAILED' || status === 'REJECTED') return 'red'
  if (status === 'RUNNING') return ''
  return 'slate'
}

function attachmentTone(status) {
  if (status === 'INDEXED' || status === 'PARSED') return 'green'
  if (status === 'FAILED' || status === 'REJECTED') return 'red'
  if (status === 'NEEDS_EXTERNAL_PARSE') return 'amber'
  return 'slate'
}

async function load(silent = false) {
  if (!silent) {
    loading.value = true
    error.value = ''
  }
  try {
    data.value = await getAdminRuns()
    updatedAt.value = new Date()
  } catch (err) {
    if (!silent) error.value = err?.response?.data?.message || '运行指标加载失败'
  } finally {
    if (!silent) loading.value = false
    scheduleRefresh()
  }
}

function scheduleRefresh() {
  clearTimeout(refreshTimer)
  refreshTimer = setTimeout(() => load(true), 4000)
}

onMounted(() => load())
onBeforeUnmount(() => clearTimeout(refreshTimer))
</script>
