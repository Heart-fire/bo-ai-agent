<template>
  <div>
    <div class="ad-page-head">
      <div>
        <h1>调度管理</h1>
        <p>配置定时全量抓取、抓取完成后自动触发向量，以及抓取并发与请求间隔。</p>
      </div>
      <div class="ad-page-actions">
        <button type="button" class="ad-btn" :disabled="loading || saving" @click="load">刷新</button>
      </div>
    </div>

    <p v-if="notice" class="ad-list-panel ad-collect-notice" :class="noticeTone" role="status">{{ notice }}</p>
    <div v-if="error" class="ad-list-panel ad-list-message" role="alert">
      <p>{{ error }}</p>
      <button type="button" class="ad-btn" @click="load">重试</button>
    </div>

    <section v-if="loaded" class="ad-list-panel ad-schedule-panel" aria-label="调度配置">
      <form class="ad-schedule-form" @submit.prevent="save">
        <h2 class="ad-schedule-title">定时全量抓取</h2>
        <div class="ad-form-row">
          <span>开启定时抓取</span>
          <div class="ad-form-control">
            <button type="button" role="switch" :aria-checked="form.scheduledEnabled" class="ad-switch" :class="{ on: form.scheduledEnabled }" @click="form.scheduledEnabled = !form.scheduledEnabled">
              <span></span>
            </button>
            <small>开启后每天到达执行时间自动发起一次全量抓取，触发方式记为「定时」</small>
          </div>
        </div>
        <label class="ad-form-row">
          <span>执行时间</span>
          <div class="ad-form-control">
            <input v-model="form.scheduleTime" class="ad-input ad-input-narrow" type="time" :disabled="!form.scheduledEnabled" />
            <small>每天固定时刻执行（默认 00:00）</small>
          </div>
        </label>
        <label class="ad-form-row">
          <span>抓取页数</span>
          <div class="ad-form-control">
            <input v-model.number="form.fullCrawlPages" class="ad-input ad-input-narrow" type="number" min="1" max="666" step="1" />
            <small>每页约 {{ pageSize }} 条，本次约抓取 <b>{{ estimatedLimit }}</b> 条（默认 7 页 ≈ 100 条）</small>
          </div>
        </label>

        <h2 class="ad-schedule-title">向量触发</h2>
        <div class="ad-form-row">
          <span>抓完自动触发向量</span>
          <div class="ad-form-control">
            <button type="button" role="switch" :aria-checked="form.vectorAutoTrigger" class="ad-switch" :class="{ on: form.vectorAutoTrigger }" @click="form.vectorAutoTrigger = !form.vectorAutoTrigger">
              <span></span>
            </button>
            <small>开启后抓取成功自动触发向量入库；关闭时仍可在批次详情手动点击「触发向量更新」</small>
          </div>
        </div>

        <h2 class="ad-schedule-title">资源控制</h2>
        <label class="ad-form-row">
          <span>并发任务数</span>
          <div class="ad-form-control">
            <input v-model.number="form.maxConcurrentRuns" class="ad-input ad-input-narrow" type="number" min="1" max="8" step="1" />
            <small>抓取线程池并发上限；同一站点同一时间仍只允许一个运行中任务</small>
          </div>
        </label>
        <label class="ad-form-row">
          <span>请求间隔（毫秒）</span>
          <div class="ad-form-control">
            <input v-model.number="form.requestIntervalMs" class="ad-input ad-input-narrow" type="number" min="0" max="60000" step="50" />
            <small>每次请求目标站点前等待的时间，保存后立即生效（默认 200 毫秒）</small>
          </div>
        </label>

        <div class="ad-schedule-actions">
          <button type="submit" class="ad-btn primary" :disabled="saving">{{ saving ? '保存中…' : '保存配置' }}</button>
          <button type="button" class="ad-btn" :disabled="saving" @click="load">放弃修改</button>
        </div>
        <p v-if="lastScheduledDate" class="ad-schedule-meta">
          上次定时触发：{{ lastScheduledDate }}<template v-if="lastScheduledRunId">（批次 #{{ lastScheduledRunId }}）</template>
        </p>
      </form>
    </section>
    <div v-else-if="loading" class="ad-list-panel ad-list-message" role="status">正在加载调度配置…</div>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { getAdminSchedule, updateAdminSchedule } from '../../api'

const loading = ref(true)
const saving = ref(false)
const loaded = ref(false)
const error = ref('')
const notice = ref('')
const noticeTone = ref('ad-success')
const pageSize = ref(15)
const lastScheduledDate = ref(null)
const lastScheduledRunId = ref(null)
let noticeTimer = null

const form = reactive({
  scheduledEnabled: false,
  scheduleTime: '00:00',
  fullCrawlPages: 7,
  vectorAutoTrigger: false,
  maxConcurrentRuns: 2,
  requestIntervalMs: 200
})

const estimatedLimit = computed(() => (Number(form.fullCrawlPages) || 0) * pageSize.value)

function flash(message, tone = 'success') {
  notice.value = message
  noticeTone.value = tone === 'error' ? 'ad-error' : 'ad-success'
  if (noticeTimer) clearTimeout(noticeTimer)
  noticeTimer = setTimeout(() => { notice.value = '' }, 4000)
}

function apply(data) {
  if (!data) return
  form.scheduledEnabled = !!data.scheduledEnabled
  form.scheduleTime = data.scheduleTime || '00:00'
  form.fullCrawlPages = data.fullCrawlPages ?? 7
  form.vectorAutoTrigger = !!data.vectorAutoTrigger
  form.maxConcurrentRuns = data.maxConcurrentRuns ?? 2
  form.requestIntervalMs = data.requestIntervalMs ?? 200
  pageSize.value = data.pageSize ?? 15
  lastScheduledDate.value = data.lastScheduledDate || null
  lastScheduledRunId.value = data.lastScheduledRunId || null
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    apply(await getAdminSchedule())
    loaded.value = true
  } catch (e) {
    error.value = e?.response?.data?.message || '调度配置加载失败'
  } finally {
    loading.value = false
  }
}

async function save() {
  const pages = Number(form.fullCrawlPages)
  const concurrency = Number(form.maxConcurrentRuns)
  const interval = Number(form.requestIntervalMs)
  if (!Number.isInteger(pages) || pages < 1 || pages > 666) {
    flash('抓取页数需为 1 至 666 的整数', 'error')
    return
  }
  if (!Number.isInteger(concurrency) || concurrency < 1 || concurrency > 8) {
    flash('并发任务数需为 1 至 8 的整数', 'error')
    return
  }
  if (!Number.isInteger(interval) || interval < 0 || interval > 60000) {
    flash('请求间隔需为 0 至 60000 的整数', 'error')
    return
  }
  saving.value = true
  try {
    const data = await updateAdminSchedule({
      scheduledEnabled: form.scheduledEnabled,
      scheduleTime: form.scheduleTime || '00:00',
      fullCrawlPages: pages,
      vectorAutoTrigger: form.vectorAutoTrigger,
      maxConcurrentRuns: concurrency,
      requestIntervalMs: interval
    })
    apply(data)
    flash('配置已保存')
  } catch (e) {
    flash(e?.response?.data?.message || '保存配置失败', 'error')
  } finally {
    saving.value = false
  }
}

onMounted(load)
onBeforeUnmount(() => {
  if (noticeTimer) clearTimeout(noticeTimer)
})
</script>
