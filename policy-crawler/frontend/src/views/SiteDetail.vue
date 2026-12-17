<template>
  <div>
    <div class="page-head">
      <div>
        <div class="title-row">
          <el-button text class="back-btn" @click="router.push('/sites')">← 返回</el-button>
          <h1 class="page-title">{{ site?.name || siteCode }}</h1>
        </div>
        <p class="page-sub">查看站点采集记录与政策数据，可在此手动发起数据抓取</p>
      </div>
      <div class="head-actions">
        <el-button :loading="loading" @click="loadOverview(policyOffset)">刷新</el-button>
        <el-button type="primary" :disabled="!!activeRun" @click="openStart">
          {{ activeRun ? '抓取中…' : '数据抓取' }}
        </el-button>
      </div>
    </div>

    <el-alert v-if="error" :title="error" type="error" :closable="false" show-icon class="mb-16">
      <template #default>
        <el-button size="small" @click="loadOverview(policyOffset)">重试</el-button>
      </template>
    </el-alert>

    <template v-if="site">
      <div class="panel info-panel">
        <div class="info-grid">
          <div class="info-item"><span class="info-label">站点名称</span><span class="info-value strong">{{ site.name }}</span></div>
          <div class="info-item"><span class="info-label">站点编码</span><span class="info-value mono">{{ site.siteCode }}</span></div>
          <div class="info-item"><span class="info-label">政策总量</span><span class="info-value num-strong">{{ site.policyCount }}</span></div>
          <div class="info-item"><span class="info-label">抓取批次数</span><span class="info-value">{{ site.batchCount }}</span></div>
          <div class="info-item"><span class="info-label">最近采集时间</span><span class="info-value">{{ formatTime(site.lastCrawledAt) }}</span></div>
          <div class="info-item">
            <span class="info-label">当前状态</span>
            <span class="info-value">
              <el-tag v-if="activeRun" type="warning" effect="light" size="small">抓取中 · {{ stageLabel(activeRun.stage) }}</el-tag>
              <span v-else class="muted">空闲</span>
            </span>
          </div>
        </div>
      </div>

      <!-- 运行中的抓取任务：阶段、进度、停止 -->
      <div v-if="activeRun" class="panel active-run">
        <div class="active-head">
          <div class="active-title">
            <span class="panel-title">当前抓取</span>
            <span class="mono">{{ activeRun.batchId }}</span>
            <el-tag type="warning" effect="light" size="small">{{ statusLabel(activeRun.status) }} · {{ stageLabel(activeRun.stage) }}</el-tag>
          </div>
          <div class="head-actions">
            <el-button size="small" :loading="acting" @click="stopRun(activeRun.id)">停止抓取</el-button>
            <el-button size="small" type="primary" plain @click="openBatch(activeRun)">查看批次</el-button>
          </div>
        </div>
        <ol class="stage-steps">
          <li v-for="(step, idx) in STAGE_STEPS" :key="step.code" :class="stepClass(activeRun, idx)">{{ step.label }}</li>
        </ol>
        <div class="progress-grid">
          <div class="progress-item">
            <div class="progress-label">索引列表</div>
            <div class="progress-value">已处理 {{ activeStats.index.processed }} / {{ activeStats.index.total }}</div>
            <div class="progress-sub">失败 {{ activeStats.index.failed }} · 忽略 {{ activeStats.index.ignored }}</div>
          </div>
          <div class="progress-item">
            <div class="progress-label">详情抓取</div>
            <div class="progress-value">成功 {{ activeStats.guide.success }} · 失败 {{ activeStats.guide.failed }}</div>
            <div class="progress-sub">新增 {{ activeStats.guide.new }} · 变更 {{ activeStats.guide.changed }} · 未变 {{ activeStats.guide.unchanged }}</div>
          </div>
          <div class="progress-item">
            <div class="progress-label">附件下载</div>
            <div class="progress-value">共 {{ activeStats.attachment.total }} 个</div>
            <div class="progress-sub">成功 {{ activeStats.attachment.success }} · 失败 {{ activeStats.attachment.failed }}</div>
          </div>
        </div>
        <div v-if="activeFailed > 0" class="active-warn">
          本次抓取已产生 {{ activeFailed }} 条失败记录，
          <el-button type="primary" link @click="openBatch(activeRun)">查看错误记录</el-button>
        </div>
      </div>

      <!-- 最近一次中断/失败的任务：展示中断阶段，可续抓 -->
      <div v-if="!activeRun && resumableRun" class="panel active-run stopped-run">
        <div class="active-head">
          <div class="active-title">
            <span class="panel-title">上次抓取未完成</span>
            <span class="mono">{{ resumableRun.batchId }}</span>
            <el-tag :type="statusTagType(resumableRun.status)" effect="light" size="small">{{ statusLabel(resumableRun.status) }} · {{ runStageText(resumableRun) }}</el-tag>
          </div>
          <div class="head-actions">
            <el-button size="small" :loading="acting" @click="resumeRun(resumableRun.id)">续抓</el-button>
            <el-button size="small" type="primary" plain @click="openBatch(resumableRun)">查看批次与错误</el-button>
          </div>
        </div>
        <ol class="stage-steps">
          <li v-for="(step, idx) in STAGE_STEPS" :key="step.code" :class="stepClass(resumableRun, idx)">{{ step.label }}</li>
        </ol>
      </div>

      <div class="panel">
        <el-tabs v-model="activeTab" class="detail-tabs">
          <el-tab-pane name="reports">
            <template #label>
              <span class="tab-label">抓取记录</span>
            </template>

            <el-table :data="reports" row-class-name="clickable-row" v-loading="loading" @row-click="openBatch">
              <el-table-column label="批次号" min-width="210">
                <template #default="{ row }">
                  <span class="strong mono-ish">{{ row.batchId }}</span>
                </template>
              </el-table-column>
              <el-table-column label="触发方式" width="90">
                <template #default="{ row }">{{ triggerLabel(row.triggerType) }}</template>
              </el-table-column>
              <el-table-column label="状态" width="100">
                <template #default="{ row }">
                  <el-tag :type="statusTagType(row.status)" effect="light" size="small">{{ statusLabel(row.status) }}</el-tag>
                </template>
              </el-table-column>
              <el-table-column label="阶段" min-width="140">
                <template #default="{ row }">
                  <span :class="{ 'stage-error-text': ['FAILED', 'STOPPED', 'PARTIAL'].includes(row.status) }">{{ runStageText(row) }}</span>
                </template>
              </el-table-column>
              <el-table-column label="总数" width="76" align="right">
                <template #default="{ row }">{{ row.stats?.guide?.total ?? row.indexCount ?? 0 }}</template>
              </el-table-column>
              <el-table-column label="新增" width="76" align="right">
                <template #default="{ row }"><span class="num-new">{{ row.stats?.guide?.new ?? 0 }}</span></template>
              </el-table-column>
              <el-table-column label="变更" width="76" align="right">
                <template #default="{ row }"><span class="num-changed">{{ row.stats?.guide?.changed ?? 0 }}</span></template>
              </el-table-column>
              <el-table-column label="未变" width="76" align="right">
                <template #default="{ row }">{{ row.stats?.guide?.unchanged ?? 0 }}</template>
              </el-table-column>
              <el-table-column label="失败" width="76" align="right">
                <template #default="{ row }">
                  <span :class="{ 'num-failed': (row.stats?.guide?.failed ?? row.failedCount ?? 0) > 0 }">{{ row.stats?.guide?.failed ?? row.failedCount ?? 0 }}</span>
                </template>
              </el-table-column>
              <el-table-column label="开始时间" width="170">
                <template #default="{ row }">{{ formatTime(row.startedAt || row.createdAt) }}</template>
              </el-table-column>
              <el-table-column label="操作" width="80" fixed="right">
                <template #default="{ row }">
                  <el-button type="primary" link @click.stop="openBatch(row)">查看</el-button>
                </template>
              </el-table-column>
              <template #empty>
                <div class="table-empty">{{ loading ? '正在加载…' : '暂无抓取记录' }}</div>
              </template>
            </el-table>
          </el-tab-pane>

          <el-tab-pane name="policies">
            <template #label>
              <span class="tab-label">政策数据</span>
            </template>

            <el-table :data="overview?.policies?.items || []" v-loading="policiesLoading" row-class-name="clickable-row" @row-click="openPolicy">
              <el-table-column label="政策标题" min-width="340">
                <template #default="{ row }">
                  <div class="cell-title">{{ row.title }}</div>
                  <div class="cell-sub">{{ row.documentNo || '暂无文号' }} · 编号 {{ row.externalId || '—' }}</div>
                </template>
              </el-table-column>
              <el-table-column label="发布日期" width="120">
                <template #default="{ row }">{{ row.publishTime || '—' }}</template>
              </el-table-column>
              <el-table-column label="有效性" width="100">
                <template #default="{ row }">
                  <el-tag v-if="row.validityStatus" :type="row.validityStatus === 'VALID' ? 'success' : 'info'" effect="plain" size="small">
                    {{ validityLabel(row.validityStatus) }}
                  </el-tag>
                  <span v-else class="muted">—</span>
                </template>
              </el-table-column>
              <el-table-column label="最近变更" width="100">
                <template #default="{ row }">
                  <el-tag :type="changeTagType(row.latestChangeType)" effect="light" size="small">{{ changeLabel(row.latestChangeType) }}</el-tag>
                </template>
              </el-table-column>
              <el-table-column label="最近批次" width="90" align="right">
                <template #default="{ row }">#{{ row.latestRunId ?? '—' }}</template>
              </el-table-column>
              <el-table-column label="最近变更时间" width="170">
                <template #default="{ row }">{{ formatTime(row.lastChangedAt) }}</template>
              </el-table-column>
              <el-table-column label="操作" width="80" fixed="right">
                <template #default="{ row }">
                  <el-button type="primary" link @click.stop="openPolicy(row)">详情</el-button>
                </template>
              </el-table-column>
              <template #empty>
                <div class="table-empty">{{ policiesLoading ? '正在加载…' : '暂无政策数据' }}</div>
              </template>
            </el-table>

            <div class="pager">
              <el-pagination
                background
                layout="total, prev, pager, next"
                :total="overview?.policies?.total || 0"
                :page-size="policyLimit"
                :current-page="policyPage"
                @current-change="changePolicyPage"
              />
            </div>
          </el-tab-pane>
        </el-tabs>
      </div>
    </template>

    <div v-else-if="loading" class="panel panel-body table-empty">正在加载站点信息…</div>

    <!-- 数据抓取弹窗 -->
    <el-dialog v-model="startVisible" title="数据抓取" width="460px" :close-on-click-modal="false">
      <el-form label-width="88px" @submit.prevent>
        <el-form-item label="抓取站点">
          <span class="strong">{{ site?.name }}（{{ siteCode }}）</span>
        </el-form-item>
        <el-form-item label="抓取数量">
          <el-input-number v-model="startForm.limit" :min="1" :max="10000" :step="10" style="width: 200px" />
          <div class="form-tip">从站点列表抓取最新 N 条政策</div>
        </el-form-item>
        <el-form-item label="批次号">
          <el-input v-model.trim="startForm.batchId" placeholder="留空自动生成" clearable />
        </el-form-item>
      </el-form>
      <div class="form-note">
        手动触发抓取。同一站点同时只允许一个运行中的任务；抓取会依次经过索引列表、详情抓取、生成清单阶段，可随时停止或续抓。
      </div>
      <el-alert v-if="startError" :title="startError" type="error" :closable="false" show-icon class="mt-12" />
      <template #footer>
        <el-button @click="startVisible = false">取消</el-button>
        <el-button type="primary" :loading="starting" @click="submitStart">开始抓取</el-button>
      </template>
    </el-dialog>

    <JsonDrawer
      v-model="drawerOpen"
      title="政策详情"
      :subtitle="drawerSubtitle"
      :data="guideData"
      :loading="drawerLoading"
      :error="drawerError"
    />
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { collectorApi } from '@/api/collector'
import {
  STAGE_STEPS,
  canResumeStatus,
  changeLabel,
  changeTagType,
  formatTime,
  isActiveStatus,
  runStageText,
  stageLabel,
  statusLabel,
  statusTagType,
  triggerLabel,
  validityLabel
} from '@/utils/format'
import JsonDrawer from '@/components/JsonDrawer.vue'

const route = useRoute()
const router = useRouter()
const siteCode = route.params.siteCode

const policyLimit = 20
const loading = ref(false)
const policiesLoading = ref(false)
const error = ref('')
const overview = ref(null)
const activeTab = ref('reports')
const policyPage = ref(1)
const policyOffset = ref(0)

const acting = ref(false)
const startVisible = ref(false)
const starting = ref(false)
const startError = ref('')
const startForm = reactive({ limit: 10, batchId: '' })

const drawerOpen = ref(false)
const drawerLoading = ref(false)
const drawerError = ref('')
const guideData = ref(null)
const drawerSubtitle = ref('')

let pollTimer = null
let wasActive = false

const site = computed(() => overview.value?.site || null)
const reports = computed(() => overview.value?.reports || [])
const activeRun = computed(() => reports.value.find((r) => isActiveStatus(r.status)) || null)
const resumableRun = computed(() => reports.value.find((r) => canResumeStatus(r.status)) || null)

const activeStats = computed(() => {
  const s = activeRun.value?.stats || {}
  return {
    index: { total: s.index?.total ?? 0, processed: s.index?.processed ?? 0, failed: s.index?.failed ?? 0, ignored: s.index?.ignored ?? 0 },
    guide: { success: s.guide?.success ?? 0, failed: s.guide?.failed ?? 0, new: s.guide?.new ?? 0, changed: s.guide?.changed ?? 0, unchanged: s.guide?.unchanged ?? 0 },
    attachment: { total: s.attachment?.total ?? 0, success: s.attachment?.success ?? 0, failed: s.attachment?.failed ?? 0 }
  }
})
const activeFailed = computed(() => activeStats.value.guide.failed + activeStats.value.index.failed + activeStats.value.attachment.failed)

function stepClass(run, idx) {
  const order = STAGE_STEPS.map((s) => s.code)
  if (run.status === 'SUCCESS' || run.stage === 'DONE') return 'done'
  let cur = 0
  if (run.stage && run.stage !== 'ROOT') {
    cur = order.indexOf(run.stage)
    if (cur < 0) return ''
  }
  if (idx < cur) return 'done'
  if (idx === cur) {
    if (isActiveStatus(run.status)) return 'active'
    return 'error'
  }
  return ''
}

async function loadOverview(offset = policyOffset.value, silent = false) {
  if (!silent) loading.value = true
  if (!silent) error.value = ''
  try {
    const data = await collectorApi.siteOverview(siteCode, policyLimit, offset)
    overview.value = data
    policyOffset.value = offset
    const hasActive = (data.reports || []).some((r) => isActiveStatus(r.status))
    if (wasActive && !hasActive) ElMessage.success('抓取任务已结束')
    wasActive = hasActive
    syncPolling(hasActive)
  } catch (e) {
    if (!silent) error.value = e.message || '加载站点详情失败'
  } finally {
    if (!silent) loading.value = false
  }
}

function syncPolling(hasActive) {
  if (hasActive && !pollTimer) {
    pollTimer = setInterval(() => loadOverview(policyOffset.value, true), 2000)
  } else if (!hasActive && pollTimer) {
    clearInterval(pollTimer)
    pollTimer = null
  }
}

async function changePolicyPage(page) {
  policyPage.value = page
  policiesLoading.value = true
  try {
    await loadOverview((page - 1) * policyLimit, true)
  } finally {
    policiesLoading.value = false
  }
}

function openStart() {
  startForm.limit = 10
  startForm.batchId = ''
  startError.value = ''
  startVisible.value = true
}

async function submitStart() {
  const limit = Number(startForm.limit)
  if (!Number.isInteger(limit) || limit < 1 || limit > 10000) {
    startError.value = '抓取数量需为 1-10000 的整数'
    return
  }
  starting.value = true
  startError.value = ''
  try {
    await collectorApi.startRun({ siteCode, limit, batchId: startForm.batchId || null, triggerType: 'MANUAL' })
    startVisible.value = false
    ElMessage.success('已开始抓取')
    await loadOverview(policyOffset.value, true)
  } catch (e) {
    startError.value = e.message || '启动抓取失败'
  } finally {
    starting.value = false
  }
}

async function stopRun(id) {
  acting.value = true
  try {
    await collectorApi.stopRun(id)
    ElMessage.success('已发送停止请求，等待当前条目处理完成')
    await loadOverview(policyOffset.value, true)
  } catch (e) {
    ElMessage.error(e.message || '停止抓取失败')
  } finally {
    acting.value = false
  }
}

async function resumeRun(id) {
  acting.value = true
  try {
    await collectorApi.resumeRun(id)
    ElMessage.success('已开始续抓')
    await loadOverview(policyOffset.value, true)
  } catch (e) {
    ElMessage.error(e.message || '续抓失败')
  } finally {
    acting.value = false
  }
}

function openBatch(row) {
  if (!row) return
  router.push({ name: 'batch-detail', params: { siteCode, id: row.id } })
}

async function openPolicy(row) {
  if (!row?.latestGuideId) return
  drawerOpen.value = true
  drawerLoading.value = true
  drawerError.value = ''
  guideData.value = null
  drawerSubtitle.value = `${row.title} · #${row.latestGuideId}`
  try {
    guideData.value = await collectorApi.guide(row.latestGuideId)
  } catch (e) {
    drawerError.value = e.message || '加载政策详情失败'
  } finally {
    drawerLoading.value = false
  }
}

onMounted(() => loadOverview(0))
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

.mt-12 {
  margin-top: 12px;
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
  min-width: 0;
}

.info-label {
  flex-shrink: 0;
  width: 84px;
  font-size: 13px;
  color: #6b7280;
}

.info-value {
  min-width: 0;
  font-size: 13px;
  color: #111827;
  overflow-wrap: anywhere;
}

.active-run {
  margin-bottom: 16px;
  padding: 16px 20px;
}

.active-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 14px;
}

.active-title {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
}

.active-warn {
  margin-top: 12px;
  font-size: 13px;
  color: #b45309;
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
  position: relative;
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

.stopped-run {
  border-color: #fde2c8;
}

.progress-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 12px;
}

.progress-item {
  padding: 10px 14px;
  background: #f8fafc;
  border-radius: 8px;
}

.progress-label {
  font-size: 12px;
  color: #6b7280;
}

.progress-value {
  margin-top: 4px;
  font-size: 14px;
  font-weight: 600;
  color: #111827;
  font-variant-numeric: tabular-nums;
}

.progress-sub {
  margin-top: 2px;
  font-size: 12px;
  color: #9ca3af;
}

.form-tip {
  width: 100%;
  margin-top: 4px;
  font-size: 12px;
  line-height: 1.4;
  color: #9ca3af;
}

.form-note {
  padding: 10px 12px;
  font-size: 12px;
  line-height: 1.6;
  color: #6b7280;
  background: #f8fafc;
  border-radius: 8px;
}

.detail-tabs :deep(.el-tabs__header) {
  padding: 4px 20px 0;
}

.tab-label {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 0 2px;
  font-size: 14px;
}

.mono-ish {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 13px;
}

.num-new {
  font-weight: 600;
  color: #10b981;
}

.num-changed {
  font-weight: 600;
  color: #f59e0b;
}

.num-failed {
  font-weight: 600;
  color: #ef4444;
}

.stage-error-text {
  color: #dc2626;
}

@media (max-width: 1000px) {
  .info-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .progress-grid {
    grid-template-columns: 1fr;
  }
}
</style>
