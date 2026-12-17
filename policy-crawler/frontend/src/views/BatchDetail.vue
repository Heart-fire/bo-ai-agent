<template>
  <div>
    <div class="page-head">
      <div>
        <div class="title-row">
          <el-button text class="back-btn" @click="goSite">← 返回</el-button>
          <h1 class="page-title">{{ detail ? detail.batchId : '抓取批次' }}</h1>
          <el-tag v-if="detail" :type="statusTagType(detail.status)" effect="light">{{ statusLabel(detail.status) }}</el-tag>
        </div>
        <p class="page-sub">{{ detail?.siteName || siteCode }}</p>
      </div>
      <div class="head-actions">
        <el-button v-if="isActive" :loading="acting" @click="stopRun">停止抓取</el-button>
        <el-button v-if="canResume" :loading="acting" @click="resumeRun">续抓</el-button>
        <el-button
          v-if="canTriggerVector"
          type="primary"
          :loading="triggering || detail?.vectorStatus === 'TRIGGERING'"
          :disabled="detail?.vectorStatus === 'TRIGGERING'"
          @click="triggerVector"
        >
          {{ detail?.vectorStatus === 'TRIGGERING' ? '向量触发中…' : (detail?.vectorStatus === 'FAILED' ? '重新触发向量' : '触发向量更新') }}
        </el-button>
        <el-button :loading="loading" @click="refresh">刷新</el-button>
      </div>
    </div>

    <el-alert v-if="error" :title="error" type="error" :closable="false" show-icon class="mb-16">
      <template #default>
        <el-button size="small" @click="refresh">重试</el-button>
      </template>
    </el-alert>

    <template v-if="detail">
      <el-alert
        v-if="interruptedText"
        :title="interruptedText"
        type="warning"
        :closable="false"
        show-icon
        class="mb-16"
      />
      <el-alert
        v-if="detail.vectorStatus === 'FAILED'"
        :title="`向量更新失败：${detail.vectorError || '未知错误'}`"
        type="error"
        :closable="false"
        show-icon
        class="mb-16"
      />

      <div class="panel info-panel">
        <div class="info-grid">
          <div class="info-item"><span class="info-label">站点</span><span class="info-value strong">{{ detail.siteName || siteCode }}</span></div>
          <div class="info-item"><span class="info-label">触发方式</span><span class="info-value">{{ triggerLabel(detail.triggerType) }}</span></div>
          <div class="info-item"><span class="info-label">当前阶段</span><span class="info-value">{{ runStageText(detail) }}</span></div>
          <div class="info-item"><span class="info-label">开始时间</span><span class="info-value">{{ formatTime(detail.startedAt || detail.createdAt) }}</span></div>
          <div class="info-item"><span class="info-label">结束时间</span><span class="info-value">{{ formatTime(detail.finishedAt) }}</span></div>
          <div class="info-item"><span class="info-label">失败数</span><span class="info-value" :class="{ 'text-danger': guideStats.failed > 0 }">{{ guideStats.failed }}</span></div>
          <div class="info-item">
            <span class="info-label">向量状态</span>
            <span class="info-value">
              <el-tag :type="vectorTagType(detail.vectorStatus)" effect="light" size="small">{{ vectorLabel(detail.vectorStatus) }}</el-tag>
              <span v-if="detail.vectorTriggeredAt" class="vector-time">{{ formatTime(detail.vectorTriggeredAt) }}</span>
            </span>
          </div>
        </div>
      </div>

      <div v-if="detail.status !== 'SUCCESS' || detail.stage !== 'DONE'" class="panel steps-panel">
        <ol class="stage-steps">
          <li v-for="(step, idx) in STAGE_STEPS" :key="step.code" :class="stepClass(idx)">{{ step.label }}</li>
        </ol>
      </div>

      <div class="panel stat-strip">
        <div class="strip-item"><span class="strip-label">处理总数</span><span class="strip-value">{{ guideStats.total }}</span></div>
        <div class="strip-item"><span class="strip-label">新增</span><span class="strip-value num-new">{{ guideStats.new }}</span></div>
        <div class="strip-item"><span class="strip-label">变更</span><span class="strip-value num-changed">{{ guideStats.changed }}</span></div>
        <div class="strip-item"><span class="strip-label">未变</span><span class="strip-value">{{ guideStats.unchanged }}</span></div>
        <div class="strip-item"><span class="strip-label">失败</span><span class="strip-value" :class="{ 'text-danger': guideStats.failed > 0 }">{{ guideStats.failed }}</span></div>
      </div>

      <div class="panel">
        <div class="panel-head">
          <div class="panel-title">阶段统计</div>
        </div>
        <div class="panel-body">
          <div class="stage-grid">
            <div class="stage-card">
              <div class="stage-title">索引列表</div>
              <div class="stage-row"><span>总数</span><b>{{ stats.index?.total ?? 0 }}</b></div>
              <div class="stage-row"><span>已处理</span><b>{{ stats.index?.processed ?? 0 }}</b></div>
              <div class="stage-row"><span>忽略</span><b>{{ stats.index?.ignored ?? 0 }}</b></div>
              <div class="stage-row"><span>失败</span><b :class="{ 'text-danger': (stats.index?.failed ?? 0) > 0 }">{{ stats.index?.failed ?? 0 }}</b></div>
            </div>
            <div class="stage-card">
              <div class="stage-title">详情抓取</div>
              <div class="stage-row"><span>总数</span><b>{{ guideStats.total }}</b></div>
              <div class="stage-row"><span>成功</span><b>{{ guideStats.success }}</b></div>
              <div class="stage-row"><span>失败</span><b :class="{ 'text-danger': guideStats.failed > 0 }">{{ guideStats.failed }}</b></div>
              <div class="stage-row"><span>新增 / 变更 / 未变</span><b>{{ guideStats.new }} / {{ guideStats.changed }} / {{ guideStats.unchanged }}</b></div>
            </div>
            <div class="stage-card">
              <div class="stage-title">附件下载</div>
              <div class="stage-row"><span>总数</span><b>{{ stats.attachment?.total ?? 0 }}</b></div>
              <div class="stage-row"><span>不同附件</span><b>{{ stats.attachment?.distinct ?? 0 }}</b></div>
              <div class="stage-row"><span>成功</span><b>{{ stats.attachment?.success ?? 0 }}</b></div>
              <div class="stage-row"><span>失败</span><b :class="{ 'text-danger': (stats.attachment?.failed ?? 0) > 0 }">{{ stats.attachment?.failed ?? 0 }}</b></div>
            </div>
          </div>
        </div>
      </div>

      <div class="panel">
        <div class="panel-head">
          <div class="panel-title">数据明细</div>
          <div class="panel-meta">共 {{ guideTotal }} 条</div>
        </div>
        <div class="panel-body">
          <el-table :data="guides" v-loading="guidesLoading" row-class-name="clickable-row" @row-click="openGuide">
            <el-table-column label="政策标题" min-width="340">
              <template #default="{ row }">
                <div class="cell-title">{{ row.title }}</div>
                <div class="cell-sub">{{ (row.issuingOrgans || []).join('、') || '—' }}</div>
              </template>
            </el-table-column>
            <el-table-column label="发布日期" width="120">
              <template #default="{ row }">{{ row.publishTime || '—' }}</template>
            </el-table-column>
            <el-table-column label="变更类型" width="100">
              <template #default="{ row }">
                <el-tag :type="changeTagType(row.changeType)" effect="light" size="small">{{ changeLabel(row.changeType) }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="有效性" width="100">
              <template #default="{ row }">{{ validityLabel(row.validityStatus) }}</template>
            </el-table-column>
            <el-table-column label="附件" width="80" align="right">
              <template #default="{ row }">{{ (row.attachmentInfo || []).length }}</template>
            </el-table-column>
            <el-table-column label="操作" width="80" fixed="right">
              <template #default="{ row }">
                <el-button type="primary" link @click.stop="openGuide(row)">查看</el-button>
              </template>
            </el-table-column>
            <template #empty>
              <div class="table-empty">{{ guidesLoading ? '正在加载…' : '暂无数据明细' }}</div>
            </template>
          </el-table>
          <div class="pager">
            <el-pagination
              background
              layout="total, prev, pager, next"
              :total="guideTotal"
              :page-size="pageSize"
              :current-page="page"
              @current-change="changePage"
            />
          </div>
        </div>
      </div>

      <div class="panel">
        <div class="panel-head">
          <div class="panel-title">错误记录</div>
          <div class="panel-meta">共 {{ errors.length }} 条</div>
        </div>
        <div class="panel-body">
          <el-table :data="errors" v-loading="errorsLoading">
            <el-table-column label="阶段" width="110">
              <template #default="{ row }">
                <el-tag size="small" type="danger" effect="plain">{{ stageLabel(row.stage) }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column label="错误类型" width="160">
              <template #default="{ row }">{{ row.errorType || row.errorCode || '—' }}</template>
            </el-table-column>
            <el-table-column prop="message" label="错误信息" min-width="320" show-overflow-tooltip />
            <el-table-column label="时间" width="170">
              <template #default="{ row }">{{ formatTime(row.createdAt) }}</template>
            </el-table-column>
            <template #empty>
              <div class="table-empty">{{ errorsLoading ? '正在加载…' : '本批次暂无错误记录' }}</div>
            </template>
          </el-table>
        </div>
      </div>

      <div class="panel">
        <div class="panel-head">
          <div class="panel-title">原始 JSON</div>
          <el-button size="small" @click="copyRaw">复制 JSON</el-button>
        </div>
        <div class="panel-body">
          <el-collapse>
            <el-collapse-item title="展开 / 收起报告数据" name="raw">
              <pre class="json-view tall">{{ pretty(sanitizedDetail) }}</pre>
            </el-collapse-item>
          </el-collapse>
        </div>
      </div>
    </template>

    <div v-else-if="loading" class="panel panel-body table-empty">正在加载批次详情…</div>

    <JsonDrawer
      v-model="drawerOpen"
      title="数据明细"
      :subtitle="drawerSubtitle"
      :data="guideData"
      :loading="drawerLoading"
      :error="drawerError"
    />
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { collectorApi } from '@/api/collector'
import {
  STAGE_STEPS,
  canResumeStatus,
  changeLabel,
  changeTagType,
  copyText,
  formatTime,
  isActiveStatus,
  pretty,
  runStageText,
  sanitizeForDisplay,
  stageLabel,
  statusLabel,
  statusTagType,
  triggerLabel,
  validityLabel,
  vectorLabel,
  vectorTagType
} from '@/utils/format'
import JsonDrawer from '@/components/JsonDrawer.vue'

const route = useRoute()
const router = useRouter()
const siteCode = route.params.siteCode
const runId = route.params.id

const pageSize = 20
const loading = ref(false)
const acting = ref(false)
const triggering = ref(false)
const error = ref('')
const detail = ref(null)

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

let pollTimer = null

const stats = computed(() => detail.value?.stats || {})
const guideStats = computed(() => ({
  total: stats.value.guide?.total ?? 0,
  success: stats.value.guide?.success ?? 0,
  failed: stats.value.guide?.failed ?? 0,
  new: stats.value.guide?.new ?? 0,
  changed: stats.value.guide?.changed ?? 0,
  unchanged: stats.value.guide?.unchanged ?? 0
}))
const isActive = computed(() => isActiveStatus(detail.value?.status))
const canResume = computed(() => canResumeStatus(detail.value?.status))
const canTriggerVector = computed(() => {
  const d = detail.value
  if (!d) return false
  return (d.status === 'SUCCESS' || d.status === 'PARTIAL') && d.vectorStatus !== 'TRIGGERING'
})
const needPolling = computed(() => isActive.value || detail.value?.vectorStatus === 'TRIGGERING')
const sanitizedDetail = computed(() => (detail.value ? sanitizeForDisplay(detail.value) : null))

const interruptedText = computed(() => {
  const d = detail.value
  if (!d) return ''
  if (['FAILED', 'STOPPED', 'PARTIAL'].includes(d.status)) {
    const stagePart = ['INDEX', 'GUIDE', 'FINALIZE'].includes(d.stage) ? `，中断阶段：${stageLabel(d.stage)}` : ''
    const base = `抓取${statusLabel(d.status)}${stagePart}`
    return d.errorMessage ? `${base}。原因：${d.errorMessage}` : base
  }
  if (d.errorMessage) return d.errorMessage
  return ''
})

function stepClass(idx) {
  const d = detail.value
  if (!d) return ''
  const order = STAGE_STEPS.map((s) => s.code)
  if (d.status === 'SUCCESS' || d.stage === 'DONE') return 'done'
  let cur = 0
  if (d.stage && d.stage !== 'ROOT') {
    cur = order.indexOf(d.stage)
    if (cur < 0) return ''
  }
  if (idx < cur) return 'done'
  if (idx === cur) return isActiveStatus(d.status) ? 'active' : 'error'
  return ''
}

async function loadDetail(silent = false) {
  if (!silent) loading.value = true
  if (!silent) error.value = ''
  try {
    detail.value = await collectorApi.batchDetail(siteCode, runId)
    syncPolling(needPolling.value)
  } catch (e) {
    if (!silent) error.value = e.message || '加载批次详情失败'
  } finally {
    if (!silent) loading.value = false
  }
}

async function loadGuides(offset = 0, silent = false) {
  if (!silent) guidesLoading.value = true
  try {
    const data = await collectorApi.guides({ site: siteCode, runId, limit: pageSize, offset })
    guides.value = data.items || []
    guideTotal.value = data.total || 0
  } catch (e) {
    if (!silent) error.value = e.message || '加载数据明细失败'
  } finally {
    if (!silent) guidesLoading.value = false
  }
}

async function loadErrors(silent = false) {
  if (!silent) errorsLoading.value = true
  try {
    const data = await collectorApi.errors({ runId, limit: 50, offset: 0 })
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
    await collectorApi.stopRun(runId)
    ElMessage.success('已发送停止请求')
    await loadDetail(true)
  } catch (e) {
    ElMessage.error(e.message || '停止抓取失败')
  } finally {
    acting.value = false
  }
}

async function resumeRun() {
  acting.value = true
  try {
    await collectorApi.resumeRun(runId)
    ElMessage.success('已开始续抓')
    await loadDetail(true)
  } catch (e) {
    ElMessage.error(e.message || '续抓失败')
  } finally {
    acting.value = false
  }
}

async function triggerVector() {
  triggering.value = true
  try {
    detail.value = await collectorApi.triggerVector(siteCode, runId)
    ElMessage.success('已触发向量更新')
    syncPolling(needPolling.value)
  } catch (e) {
    ElMessage.error(e.message || '触发向量更新失败')
  } finally {
    triggering.value = false
  }
}

function goSite() {
  router.push({ name: 'site-detail', params: { siteCode } })
}

async function openGuide(row) {
  if (!row?.id) return
  drawerOpen.value = true
  drawerLoading.value = true
  drawerError.value = ''
  guideData.value = null
  drawerSubtitle.value = `${row.title} · #${row.id}`
  try {
    guideData.value = await collectorApi.guide(row.id)
  } catch (e) {
    drawerError.value = e.message || '加载数据明细失败'
  } finally {
    drawerLoading.value = false
  }
}

async function copyRaw() {
  const ok = await copyText(pretty(sanitizedDetail.value))
  ElMessage[ok ? 'success' : 'error'](ok ? '已复制到剪贴板' : '复制失败')
}

onMounted(() => {
  loadDetail()
  loadGuides(0)
  loadErrors()
})
onBeforeUnmount(() => {
  if (pollTimer) clearInterval(pollTimer)
})
</script>

<style scoped>
.title-row {
  display: flex;
  align-items: center;
  gap: 10px;
}

.back-btn {
  padding: 0 4px;
  font-size: 14px;
  color: #6b7280;
}

.mb-16 {
  margin-bottom: 16px;
}

.info-panel {
  margin-bottom: 16px;
  padding: 16px 20px;
}

.info-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 14px 24px;
}

.info-item {
  display: flex;
  align-items: center;
  gap: 10px;
}

.info-label {
  flex-shrink: 0;
  width: 70px;
  font-size: 13px;
  color: #6b7280;
}

.info-value {
  font-size: 13px;
  color: #111827;
}

.vector-time {
  margin-left: 8px;
  font-size: 12px;
  color: #9ca3af;
}

.steps-panel {
  margin-bottom: 16px;
  padding: 14px 20px;
}

.steps-panel .stage-steps {
  margin: 0;
}

.stat-strip {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  margin-bottom: 16px;
  padding: 16px 20px;
}

.strip-item {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding-left: 16px;
  border-left: 1px solid #eef2f7;
}

.strip-item:first-child {
  padding-left: 0;
  border-left: none;
}

.strip-label {
  font-size: 12px;
  color: #6b7280;
}

.strip-value {
  font-size: 20px;
  font-weight: 700;
  line-height: 1.3;
  color: #111827;
  font-variant-numeric: tabular-nums;
}

.text-danger {
  color: #ef4444;
}

.num-new {
  color: #10b981;
}

.num-changed {
  color: #f59e0b;
}

/* 阶段步骤条 */
.stage-steps {
  display: flex;
  gap: 8px;
  margin: 0 0 14px;
  padding: 0;
  list-style: none;
  counter-reset: step;
}

.stage-steps li {
  display: flex;
  flex: 1;
  align-items: center;
  gap: 8px;
  padding: 8px 12px;
  font-size: 13px;
  color: #9ca3af;
  background: #f8fafc;
  border: 1px solid #eef2f7;
  border-radius: 8px;
  counter-increment: step;
}

.stage-steps li::before {
  display: grid;
  flex-shrink: 0;
  place-items: center;
  width: 20px;
  height: 20px;
  font-size: 12px;
  content: counter(step);
  background: #e5e7eb;
  border-radius: 50%;
}

.stage-steps li.done {
  color: #059669;
  background: #ecfdf5;
  border-color: #d1fae5;
}

.stage-steps li.done::before {
  color: #fff;
  content: '✓';
  background: #10b981;
}

.stage-steps li.active {
  font-weight: 600;
  color: #2563eb;
  background: #eaf2ff;
  border-color: #bfdbfe;
}

.stage-steps li.active::before {
  color: #fff;
  background: #3b82f6;
}

.stage-steps li.error {
  font-weight: 600;
  color: #dc2626;
  background: #fef2f2;
  border-color: #fecaca;
}

.stage-steps li.error::before {
  color: #fff;
  content: '!';
  background: #ef4444;
}

.stage-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 12px;
}

.stage-card {
  padding: 14px 16px;
  background: #f8fafc;
  border: 1px solid #eef2f7;
  border-radius: 10px;
}

.stage-title {
  margin-bottom: 8px;
  font-size: 13px;
  font-weight: 600;
  color: #111827;
}

.stage-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 3px 0;
  font-size: 13px;
  color: #6b7280;
}

.stage-row b {
  font-weight: 600;
  color: #111827;
  font-variant-numeric: tabular-nums;
}

@media (max-width: 1000px) {
  .info-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .stat-strip {
    grid-template-columns: repeat(3, minmax(0, 1fr));
    gap: 12px 0;
  }

  .stage-grid {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 700px) {
  .stat-strip {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}
</style>
