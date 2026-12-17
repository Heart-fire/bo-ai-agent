<template>
  <div>
    <div class="ad-page-head">
      <div>
        <h1>{{ batch ? batch.batchId : '抓取批次详情' }}</h1>
        <p v-if="batch">{{ batch.siteName || siteCode }}</p>
      </div>
      <div class="ad-page-actions">
        <RouterLink :to="{ name: 'AdminSourceSite', params: { siteCode } }" class="ad-btn">返回站点详情</RouterLink>
        <button v-if="isActive" type="button" class="ad-btn" :disabled="acting" @click="stopRun">停止抓取</button>
        <button v-if="canResume" type="button" class="ad-btn" :disabled="acting" @click="resumeRun">续抓</button>
        <button
          v-if="canTriggerVector"
          type="button"
          class="ad-btn primary"
          :disabled="triggering || (batch && batch.vectorStatus === 'TRIGGERING')"
          @click="triggerVector"
        >
          {{ batch && batch.vectorStatus === 'TRIGGERING' ? '向量触发中…' : (batch && batch.vectorStatus === 'FAILED' ? '重新触发向量' : '触发向量更新') }}
        </button>
        <button type="button" class="ad-btn" :disabled="loading" @click="refresh">刷新</button>
      </div>
    </div>

    <p v-if="notice" class="ad-list-panel ad-collect-notice" :class="noticeTone" role="status">{{ notice }}</p>

    <div v-if="loading" class="ad-list-panel ad-list-message" role="status">正在加载批次详情…</div>
    <div v-else-if="error && !batch" class="ad-list-panel ad-list-message" role="alert">
      <p>{{ error }}</p>
      <button type="button" class="ad-btn" @click="refresh">重试</button>
    </div>

    <template v-else-if="batch">
      <p v-if="interruptedText" class="ad-list-panel ad-collect-alert" role="alert">{{ interruptedText }}</p>
      <p v-if="batch.vectorStatus === 'FAILED'" class="ad-list-panel ad-collect-alert ad-collect-alert-error" role="alert">
        向量更新失败：{{ batch.vectorError || '未知错误' }}
      </p>

      <section class="ad-list-panel ad-collect-info" aria-label="批次信息">
        <div class="ad-heading-row">
          <h2>{{ batch.batchId }}</h2>
          <span class="ad-status" :data-tone="statusInfo(batch.status).tone">{{ statusInfo(batch.status).label }}</span>
        </div>
        <dl class="ad-site-facts ad-collect-facts">
          <div><dt>站点</dt><dd>{{ batch.siteName || siteCode }}</dd></div>
          <div><dt>触发方式</dt><dd>{{ triggerLabel(batch.triggerType) }}</dd></div>
          <div><dt>当前阶段</dt><dd>{{ runStageText(batch) }}</dd></div>
          <div><dt>开始时间</dt><dd>{{ formatAdminTime(batch.startedAt || batch.createdAt) }}</dd></div>
          <div><dt>结束时间</dt><dd>{{ formatAdminTime(batch.finishedAt) }}</dd></div>
          <div><dt>失败数</dt><dd :class="{ 'ad-danger-text': guideStats.failed > 0 }">{{ guideStats.failed }}</dd></div>
          <div>
            <dt>向量状态</dt>
            <dd>
              <div class="ad-vector-cell">
                <span class="ad-status" :data-tone="vectorInfo(batch.vectorStatus).tone">{{ vectorInfo(batch.vectorStatus).label }}</span>
                <span v-if="batch.vectorTriggeredAt" class="ad-vector-time">{{ formatAdminTime(batch.vectorTriggeredAt) }}</span>
              </div>
            </dd>
          </div>
        </dl>
      </section>

      <section v-if="batch.vectorResult" class="ad-list-panel" aria-labelledby="vector-result-heading">
        <div class="ad-list-head">
          <div>
            <h2 id="vector-result-heading">向量发布核验</h2>
            <p>{{ vectorResultSummary(batch.vectorResult) }}</p>
          </div>
        </div>
        <div v-if="vectorEntries.length" class="ad-table-wrap">
          <table class="ad-table">
            <thead>
              <tr>
                <th scope="col">目标条目</th>
                <th scope="col">变更类型</th>
                <th scope="col">文档</th>
                <th scope="col">已索引</th>
                <th scope="col">元数据一致</th>
                <th scope="col">结果</th>
                <th scope="col">废止日期</th>
                <th scope="col">有效性</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="(p, i) in vectorEntries" :key="p.externalId || i">
                <td>
                  <div class="ad-record-title">{{ p.externalId || '—' }}</div>
                  <div v-if="p.title" class="ad-cell-muted ad-cell-sub">{{ p.title }}</div>
                </td>
                <td><span class="ad-status" :data-tone="changeInfo(p.changeType).tone">{{ changeInfo(p.changeType).label }}</span></td>
                <td>{{ p.found ? '已找到' : '未找到' }}</td>
                <td>{{ p.indexed ? '是' : '否' }}</td>
                <td>{{ p.metadataMatches ? '是' : '否' }}</td>
                <td><span class="ad-status" :data-tone="vectorReasonTone(p.reason)">{{ vectorReasonLabel(p.reason) }}</span></td>
                <td>{{ p.abolitionDate || '—' }}</td>
                <td>{{ validityLabel(p.validityStatus) }}</td>
              </tr>
            </tbody>
          </table>
        </div>
      </section>

      <section v-if="batch.status !== 'SUCCESS' || batch.stage !== 'DONE'" class="ad-list-panel ad-run-card" aria-label="抓取阶段">
        <ol class="ad-steps">
          <li v-for="(step, idx) in STAGE_STEPS" :key="step.code" :class="stepClass(batch.status, batch.stage, idx)">{{ step.label }}</li>
        </ol>
      </section>

      <section class="ad-list-panel ad-stat-strip" aria-label="批次统计">
        <div><span>处理总数</span><strong>{{ guideStats.total }}</strong></div>
        <div><span>新增</span><strong>{{ guideStats.new }}</strong></div>
        <div><span>变更</span><strong>{{ guideStats.changed }}</strong></div>
        <div><span>未变</span><strong>{{ guideStats.unchanged }}</strong></div>
        <div><span>失败</span><strong :class="{ 'ad-danger-text': guideStats.failed > 0 }">{{ guideStats.failed }}</strong></div>
      </section>

      <section class="ad-list-panel" aria-labelledby="stage-stats-heading">
        <div class="ad-list-head">
          <div><h2 id="stage-stats-heading">阶段统计</h2></div>
        </div>
        <div class="ad-stage-grid">
          <div class="ad-stage-card">
            <h3>索引列表</h3>
            <dl>
              <div><dt>总数</dt><dd>{{ num(stats.index, 'total') }}</dd></div>
              <div><dt>已处理</dt><dd>{{ num(stats.index, 'processed') }}</dd></div>
              <div><dt>忽略</dt><dd>{{ num(stats.index, 'ignored') }}</dd></div>
              <div><dt>失败</dt><dd :class="{ 'ad-danger-text': num(stats.index, 'failed') > 0 }">{{ num(stats.index, 'failed') }}</dd></div>
            </dl>
          </div>
          <div class="ad-stage-card">
            <h3>详情抓取</h3>
            <dl>
              <div><dt>总数</dt><dd>{{ guideStats.total }}</dd></div>
              <div><dt>成功</dt><dd>{{ guideStats.success }}</dd></div>
              <div><dt>失败</dt><dd :class="{ 'ad-danger-text': guideStats.failed > 0 }">{{ guideStats.failed }}</dd></div>
              <div><dt>新增 / 变更 / 未变</dt><dd>{{ guideStats.new }} / {{ guideStats.changed }} / {{ guideStats.unchanged }}</dd></div>
            </dl>
          </div>
          <div class="ad-stage-card">
            <h3>附件下载</h3>
            <dl>
              <div><dt>总数</dt><dd>{{ num(stats.attachment, 'total') }}</dd></div>
              <div><dt>不同附件</dt><dd>{{ num(stats.attachment, 'distinct') }}</dd></div>
              <div><dt>成功</dt><dd>{{ num(stats.attachment, 'success') }}</dd></div>
              <div><dt>失败</dt><dd :class="{ 'ad-danger-text': num(stats.attachment, 'failed') > 0 }">{{ num(stats.attachment, 'failed') }}</dd></div>
            </dl>
          </div>
        </div>
      </section>

      <section class="ad-list-panel" aria-labelledby="guides-heading">
        <div class="ad-list-head">
          <div><h2 id="guides-heading">数据明细</h2><p>共 {{ guideTotal }} 条</p></div>
        </div>
        <div v-if="guidesLoading" class="ad-list-message" role="status">正在加载…</div>
        <template v-else>
          <div class="ad-table-wrap">
            <table class="ad-table">
              <thead>
                <tr>
                  <th scope="col">政策标题</th>
                  <th scope="col">发布日期</th>
                  <th scope="col">变更类型</th>
                  <th scope="col">有效性</th>
                  <th scope="col" class="num">附件</th>
                  <th scope="col" class="actions">操作</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="g in guides" :key="g.id">
                  <td>
                    <div class="ad-record-title">{{ g.title }}</div>
                    <div class="ad-cell-muted ad-cell-sub">{{ (g.issuingOrgans || []).join('、') || '—' }}</div>
                  </td>
                  <td>{{ g.publishTime || '—' }}</td>
                  <td><span class="ad-status" :data-tone="changeInfo(g.changeType).tone">{{ changeInfo(g.changeType).label }}</span></td>
                  <td>{{ validityLabel(g.validityStatus) }}</td>
                  <td class="num">{{ (g.attachmentInfo || []).length }}</td>
                  <td class="actions"><button type="button" class="ad-link-btn" @click="openGuide(g)">查看</button></td>
                </tr>
                <tr v-if="!guides.length"><td colspan="6" class="ad-empty">暂无数据明细</td></tr>
              </tbody>
            </table>
          </div>
          <AdminPagination :total="guideTotal" :page="page" :size="pageSize" unit="条明细" @change="changePage" />
        </template>
      </section>

      <section class="ad-list-panel" aria-labelledby="errors-heading">
        <div class="ad-list-head">
          <div><h2 id="errors-heading">错误记录</h2><p>共 {{ errors.length }} 条</p></div>
        </div>
        <div class="ad-table-wrap">
          <table class="ad-table">
            <thead>
              <tr>
                <th scope="col">阶段</th>
                <th scope="col">错误类型</th>
                <th scope="col">错误信息</th>
                <th scope="col">时间</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="e in errors" :key="e.id">
                <td><span class="ad-status" data-tone="red">{{ stageLabel(e.stage) }}</span></td>
                <td>{{ e.errorType || e.errorCode || '—' }}</td>
                <td>{{ e.message || '—' }}</td>
                <td class="ad-cell-time">{{ formatAdminTime(e.createdAt) }}</td>
              </tr>
              <tr v-if="!errors.length"><td colspan="4" class="ad-empty">{{ errorsLoading ? '正在加载…' : '本批次暂无错误记录' }}</td></tr>
            </tbody>
          </table>
        </div>
      </section>

    </template>

    <CollectorJsonDrawer
      :open="drawerOpen"
      title="数据明细"
      :subtitle="drawerSubtitle"
      :data="guideData"
      :loading="drawerLoading"
      :error="drawerError"
      @close="drawerOpen = false"
    />
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import {
  getAdminErrors,
  getAdminGuide,
  getAdminGuides,
  getAdminSourceBatch,
  resumeAdminRun,
  stopAdminRun,
  triggerAdminVector
} from '../../api'
import AdminPagination from './AdminPagination.vue'
import CollectorJsonDrawer from './CollectorJsonDrawer.vue'
import { formatAdminTime } from './admin-format'
import {
  STAGE_STEPS,
  canResumeStatus,
  changeInfo,
  isActiveStatus,
  runStageText,
  stageLabel,
  statusInfo,
  stepClass,
  triggerLabel,
  validityLabel,
  vectorInfo,
  vectorReasonLabel,
  vectorReasonTone,
  vectorResultSummary
} from './collector-utils'

const route = useRoute()
const siteCode = computed(() => route.params.siteCode)
const batchId = computed(() => route.params.batchId)

const pageSize = 20
const loading = ref(true)
const acting = ref(false)
const triggering = ref(false)
const error = ref('')
const batch = ref(null)

const guides = ref([])
const guideTotal = ref(0)
const page = ref(1)
const guidesLoading = ref(false)

const errors = ref([])
const errorsLoading = ref(false)

const drawerOpen = ref(false)
const drawerLoading = ref(false)
const drawerError = ref('')
const guideData = ref(null)
const drawerSubtitle = ref('')

const notice = ref('')
const noticeTone = ref('ad-success')
let noticeTimer = null
let pollTimer = null

const stats = computed(() => batch.value?.stats || {})
const guideStats = computed(() => ({
  total: stats.value.guide?.total ?? 0,
  success: stats.value.guide?.success ?? 0,
  failed: stats.value.guide?.failed ?? 0,
  new: stats.value.guide?.new ?? 0,
  changed: stats.value.guide?.changed ?? 0,
  unchanged: stats.value.guide?.unchanged ?? 0
}))
const isActive = computed(() => isActiveStatus(batch.value?.status))
const canResume = computed(() => canResumeStatus(batch.value?.status))
const canTriggerVector = computed(() => {
  const b = batch.value
  if (!b) return false
  return (b.status === 'SUCCESS' || b.status === 'PARTIAL') && b.vectorStatus !== 'TRIGGERING'
})
const needPolling = computed(() => isActive.value || batch.value?.vectorStatus === 'TRIGGERING')
const vectorEntries = computed(() => {
  const list = batch.value?.vectorResult?.publication
  return Array.isArray(list) ? list : []
})

const interruptedText = computed(() => {
  const b = batch.value
  if (!b) return ''
  if (['FAILED', 'STOPPED', 'PARTIAL'].includes(b.status)) {
    const stagePart = ['INDEX', 'GUIDE', 'FINALIZE'].includes(b.stage) ? `，中断阶段：${stageLabel(b.stage)}` : ''
    const base = `抓取${statusInfo(b.status).label}${stagePart}`
    return b.errorMessage ? `${base}。原因：${b.errorMessage}` : base
  }
  if (b.errorMessage) return b.errorMessage
  return ''
})

function num(section, key) {
  return section?.[key] ?? 0
}

function flash(message, tone = 'success') {
  notice.value = message
  noticeTone.value = tone === 'error' ? 'ad-error' : 'ad-success'
  if (noticeTimer) clearTimeout(noticeTimer)
  noticeTimer = setTimeout(() => { notice.value = '' }, 4000)
}

async function loadDetail(silent = false) {
  if (!silent) loading.value = true
  if (!silent) error.value = ''
  try {
    batch.value = await getAdminSourceBatch(siteCode.value, batchId.value)
    error.value = ''
    syncPolling(needPolling.value)
  } catch (e) {
    if (!silent) error.value = e?.response?.data?.message || '抓取批次加载失败'
  } finally {
    if (!silent) loading.value = false
  }
}

async function loadGuides(offset = 0, silent = false) {
  if (!silent) guidesLoading.value = true
  try {
    const data = await getAdminGuides({ site: siteCode.value, runId: batchId.value, limit: pageSize, offset })
    guides.value = data.items || []
    guideTotal.value = data.total || 0
  } catch (e) {
    if (!silent) error.value = e?.response?.data?.message || '数据明细加载失败'
  } finally {
    if (!silent) guidesLoading.value = false
  }
}

async function loadErrors(silent = false) {
  if (!silent) errorsLoading.value = true
  try {
    const data = await getAdminErrors({ runId: batchId.value, limit: 50, offset: 0 })
    errors.value = data.items || []
  } catch {
    if (!silent) errors.value = []
  } finally {
    if (!silent) errorsLoading.value = false
  }
}

function syncPolling(active) {
  if (active && !pollTimer) {
    pollTimer = setInterval(() => {
      loadDetail(true)
      loadGuides((page.value - 1) * pageSize, true)
      loadErrors(true)
    }, 2000)
  } else if (!active && pollTimer) {
    clearInterval(pollTimer)
    pollTimer = null
  }
}

function refresh() {
  page.value = 1
  loadDetail()
  loadGuides(0)
  loadErrors()
}

function changePage(p) {
  page.value = p
  loadGuides((p - 1) * pageSize)
}

async function stopRun() {
  acting.value = true
  try {
    await stopAdminRun(batchId.value)
    flash('已发送停止请求')
    await loadDetail(true)
  } catch (e) {
    flash(e?.response?.data?.message || '停止抓取失败', 'error')
  } finally {
    acting.value = false
  }
}

async function resumeRun() {
  acting.value = true
  try {
    await resumeAdminRun(batchId.value)
    flash('已开始续抓')
    await loadDetail(true)
  } catch (e) {
    flash(e?.response?.data?.message || '续抓失败', 'error')
  } finally {
    acting.value = false
  }
}

async function triggerVector() {
  triggering.value = true
  try {
    batch.value = await triggerAdminVector(siteCode.value, batchId.value)
    flash('已触发向量更新')
    // 返回的是批次详情但缺少 siteName 时沿用原站点名
    if (batch.value && !batch.value.siteName) batch.value.siteName = batch.value.siteName || siteCode.value
    syncPolling(needPolling.value)
  } catch (e) {
    flash(e?.response?.data?.message || '触发向量更新失败', 'error')
  } finally {
    triggering.value = false
  }
}

async function openGuide(row) {
  if (!row?.id) return
  drawerOpen.value = true
  drawerLoading.value = true
  drawerError.value = ''
  guideData.value = null
  drawerSubtitle.value = `${row.title} · #${row.id}`
  try {
    guideData.value = await getAdminGuide(row.id)
  } catch (e) {
    drawerError.value = e?.response?.data?.message || '加载数据明细失败'
  } finally {
    drawerLoading.value = false
  }
}

function resetState() {
  batch.value = null
  guides.value = []
  guideTotal.value = 0
  errors.value = []
  page.value = 1
  error.value = ''
  notice.value = ''
  if (pollTimer) {
    clearInterval(pollTimer)
    pollTimer = null
  }
}

watch([siteCode, batchId], () => {
  resetState()
  loadDetail()
  loadGuides(0)
  loadErrors()
}, { immediate: true })

onBeforeUnmount(() => {
  if (pollTimer) clearInterval(pollTimer)
  if (noticeTimer) clearTimeout(noticeTimer)
})
</script>
