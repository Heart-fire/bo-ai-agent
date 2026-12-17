<template>
  <div>
    <div class="ad-page-head">
      <div>
        <h1>{{ site ? site.name : '站点详情' }}</h1>
        <p>查看站点采集记录与政策数据，可在此手动发起数据抓取。</p>
      </div>
      <div class="ad-page-actions">
        <RouterLink to="/admin/resources" class="ad-btn">返回站点列表</RouterLink>
        <button type="button" class="ad-btn" :disabled="loading" @click="loadOverview(policyOffset)">刷新</button>
        <button type="button" class="ad-btn primary" :disabled="!!activeRun || starting" @click="openStart">
          {{ activeRun ? '抓取中…' : '数据抓取' }}
        </button>
      </div>
    </div>

    <p v-if="notice" class="ad-list-panel ad-collect-notice" :class="noticeTone" role="status">{{ notice }}</p>
    <div v-if="error" class="ad-list-panel ad-list-message" role="alert">
      <p>{{ error }}</p>
      <button type="button" class="ad-btn" @click="loadOverview(policyOffset)">重试</button>
    </div>

    <template v-if="site">
      <section class="ad-list-panel ad-collect-info" aria-label="站点信息">
        <dl class="ad-site-facts ad-collect-facts">
          <div><dt>站点名称</dt><dd>{{ site.name }}</dd></div>
          <div><dt>站点编码</dt><dd>{{ site.siteCode }}</dd></div>
          <div><dt>政策总量</dt><dd>{{ formatCount(site.policyCount) }}</dd></div>
          <div><dt>抓取批次数</dt><dd>{{ formatCount(site.batchCount) }}</dd></div>
          <div><dt>最近采集时间</dt><dd>{{ formatAdminTime(site.lastCrawledAt) }}</dd></div>
          <div>
            <dt>当前状态</dt>
            <dd>
              <span v-if="activeRun" class="ad-status" data-tone="blue">抓取中 · {{ stageLabel(activeRun.stage) }}</span>
              <span v-else class="ad-cell-muted">空闲</span>
            </dd>
          </div>
        </dl>
      </section>

      <section v-if="activeRun" class="ad-list-panel ad-run-card" aria-label="当前抓取任务">
        <div class="ad-list-head">
          <div>
            <h2>当前抓取</h2>
            <p>{{ activeRun.batchId }} · {{ statusInfo(activeRun.status).label }} · {{ stageLabel(activeRun.stage) }}</p>
          </div>
          <div class="ad-page-actions">
            <button type="button" class="ad-btn" :disabled="acting" @click="stopRun(activeRun.id)">停止抓取</button>
            <RouterLink :to="{ name: 'AdminSourceBatch', params: { siteCode, batchId: activeRun.id } }" class="ad-btn primary">查看批次</RouterLink>
          </div>
        </div>
        <ol class="ad-steps">
          <li v-for="(step, idx) in STAGE_STEPS" :key="step.code" :class="stepClass(activeRun.status, activeRun.stage, idx)">{{ step.label }}</li>
        </ol>
        <div class="ad-progress-grid">
          <div class="ad-progress-item">
            <span>索引列表</span>
            <strong>已处理 {{ activeStats.index.processed }} / {{ activeStats.index.total }}</strong>
            <small>失败 {{ activeStats.index.failed }} · 忽略 {{ activeStats.index.ignored }}</small>
          </div>
          <div class="ad-progress-item">
            <span>详情抓取</span>
            <strong>成功 {{ activeStats.guide.success }} · 失败 {{ activeStats.guide.failed }}</strong>
            <small>新增 {{ activeStats.guide.new }} · 变更 {{ activeStats.guide.changed }} · 未变 {{ activeStats.guide.unchanged }}</small>
          </div>
          <div class="ad-progress-item">
            <span>附件下载</span>
            <strong>共 {{ activeStats.attachment.total }} 个</strong>
            <small>成功 {{ activeStats.attachment.success }} · 失败 {{ activeStats.attachment.failed }}</small>
          </div>
        </div>
        <p v-if="activeFailed > 0" class="ad-warning">
          本次抓取已产生 {{ activeFailed }} 条失败记录，
          <RouterLink :to="{ name: 'AdminSourceBatch', params: { siteCode, batchId: activeRun.id } }">查看错误记录</RouterLink>
        </p>
      </section>

      <section v-if="!activeRun && resumableRun" class="ad-list-panel ad-run-card ad-run-stopped" aria-label="未完成的抓取任务">
        <div class="ad-list-head">
          <div>
            <h2>上次抓取未完成</h2>
            <p>{{ resumableRun.batchId }} · {{ statusInfo(resumableRun.status).label }} · {{ runStageText(resumableRun) }}</p>
          </div>
          <div class="ad-page-actions">
            <button type="button" class="ad-btn primary" :disabled="acting" @click="resumeRun(resumableRun.id)">续抓</button>
            <RouterLink :to="{ name: 'AdminSourceBatch', params: { siteCode, batchId: resumableRun.id } }" class="ad-btn">查看批次与错误</RouterLink>
          </div>
        </div>
        <ol class="ad-steps">
          <li v-for="(step, idx) in STAGE_STEPS" :key="step.code" :class="stepClass(resumableRun.status, resumableRun.stage, idx)">{{ step.label }}</li>
        </ol>
      </section>

      <section class="ad-list-panel" aria-label="站点数据">
        <div class="ad-collect-tabs" role="tablist">
          <button type="button" role="tab" :aria-selected="activeTab === 'reports'" :class="{ active: activeTab === 'reports' }" @click="activeTab = 'reports'">抓取记录</button>
          <button type="button" role="tab" :aria-selected="activeTab === 'policies'" :class="{ active: activeTab === 'policies' }" @click="activeTab = 'policies'">政策数据</button>
        </div>

        <template v-if="activeTab === 'reports'">
          <div class="ad-table-wrap">
            <table class="ad-table">
              <thead>
                <tr>
                  <th scope="col">批次号</th>
                  <th scope="col">触发方式</th>
                  <th scope="col">状态</th>
                  <th scope="col">阶段</th>
                  <th scope="col" class="num">总数</th>
                  <th scope="col" class="num">新增</th>
                  <th scope="col" class="num">变更</th>
                  <th scope="col" class="num">未变</th>
                  <th scope="col" class="num">失败</th>
                  <th scope="col">开始时间</th>
                  <th scope="col" class="actions">操作</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="run in reports" :key="run.id">
                  <td class="ad-record-title">{{ run.batchId }}</td>
                  <td>{{ triggerLabel(run.triggerType) }}</td>
                  <td><span class="ad-status" :data-tone="statusInfo(run.status).tone">{{ statusInfo(run.status).label }}</span></td>
                  <td :class="{ 'ad-stage-error': ['FAILED', 'STOPPED', 'PARTIAL'].includes(run.status) }">{{ runStageText(run) }}</td>
                  <td class="num">{{ guideStat(run, 'total') }}</td>
                  <td class="num">{{ guideStat(run, 'new') }}</td>
                  <td class="num">{{ guideStat(run, 'changed') }}</td>
                  <td class="num">{{ guideStat(run, 'unchanged') }}</td>
                  <td class="num">{{ guideStat(run, 'failed') }}</td>
                  <td class="ad-cell-time">{{ formatAdminTime(run.startedAt || run.createdAt) }}</td>
                  <td class="actions">
                    <RouterLink :to="{ name: 'AdminSourceBatch', params: { siteCode, batchId: run.id } }" :aria-label="`查看批次 ${run.batchId}`">查看</RouterLink>
                  </td>
                </tr>
                <tr v-if="!reports.length">
                  <td colspan="11" class="ad-empty">{{ loading ? '正在加载…' : '暂无抓取记录' }}</td>
                </tr>
              </tbody>
            </table>
          </div>
        </template>

        <template v-else>
          <div class="ad-table-wrap">
            <table class="ad-table">
              <thead>
                <tr>
                  <th scope="col">政策标题</th>
                  <th scope="col">发布日期</th>
                  <th scope="col">有效性</th>
                  <th scope="col">最近变更</th>
                  <th scope="col" class="num">最近批次</th>
                  <th scope="col">最近变更时间</th>
                  <th scope="col" class="actions">操作</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="p in policies.items" :key="p.id">
                  <td>
                    <div class="ad-record-title">{{ p.title }}</div>
                    <div class="ad-cell-muted ad-cell-sub">{{ p.documentNo || '暂无文号' }} · 编号 {{ p.externalId || '—' }}</div>
                  </td>
                  <td>{{ p.publishTime || '—' }}</td>
                  <td>{{ validityLabel(p.validityStatus) }}</td>
                  <td><span class="ad-status" :data-tone="changeInfo(p.latestChangeType).tone">{{ changeInfo(p.latestChangeType).label }}</span></td>
                  <td class="num">{{ p.latestRunId != null ? '#' + p.latestRunId : '—' }}</td>
                  <td class="ad-cell-time">{{ formatAdminTime(p.lastChangedAt) }}</td>
                  <td class="actions">
                    <button type="button" class="ad-link-btn" @click="openPolicy(p)">详情</button>
                  </td>
                </tr>
                <tr v-if="!policies.items.length">
                  <td colspan="7" class="ad-empty">{{ policiesLoading ? '正在加载…' : '暂无政策数据' }}</td>
                </tr>
              </tbody>
            </table>
          </div>
          <AdminPagination :total="policies.total" :page="policyPage" :size="policyLimit" unit="条政策" :busy="policiesLoading" @change="changePolicyPage" />
        </template>
      </section>
    </template>

    <div v-else-if="loading" class="ad-list-panel ad-list-message" role="status">正在加载站点信息…</div>

    <!-- 数据抓取弹窗 -->
    <div v-if="startOpen" class="ad-modal-mask" @click.self="startOpen = false">
      <div class="ad-modal" role="dialog" aria-modal="true" aria-label="数据抓取">
        <header class="ad-modal-head">
          <div>
            <h2>数据抓取</h2>
            <p>手动触发抓取，同一站点同时只允许一个运行中的任务。</p>
          </div>
          <button type="button" class="ad-btn" @click="startOpen = false">关闭</button>
        </header>
        <div class="ad-modal-body">
          <div class="ad-form-row"><span>抓取站点</span><strong>{{ site ? site.name : siteCode }}（{{ siteCode }}）</strong></div>
          <label class="ad-form-row">
            <span>抓取数量</span>
            <input v-model.number="startForm.limit" class="ad-input" type="number" min="1" max="10000" step="10" />
          </label>
          <label class="ad-form-row">
            <span>批次号</span>
            <input v-model.trim="startForm.batchId" class="ad-input" type="text" placeholder="留空自动生成" />
          </label>
          <p class="ad-form-note">抓取会依次经过索引列表、详情抓取、生成清单阶段，可随时停止或续抓。</p>
          <p v-if="startError" class="ad-error">{{ startError }}</p>
        </div>
        <footer class="ad-modal-foot">
          <button type="button" class="ad-btn" :disabled="starting" @click="startOpen = false">取消</button>
          <button type="button" class="ad-btn primary" :disabled="starting" @click="submitStart">{{ starting ? '提交中…' : '开始抓取' }}</button>
        </footer>
      </div>
    </div>

    <CollectorJsonDrawer
      :open="drawerOpen"
      title="政策详情"
      :subtitle="drawerSubtitle"
      :data="guideData"
      :loading="drawerLoading"
      :error="drawerError"
      @close="drawerOpen = false"
    />
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import {
  getAdminGuide,
  getAdminSourceOverview,
  resumeAdminRun,
  startAdminRun,
  stopAdminRun
} from '../../api'
import AdminPagination from './AdminPagination.vue'
import CollectorJsonDrawer from './CollectorJsonDrawer.vue'
import { formatAdminTime, formatCount } from './admin-format'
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
  validityLabel
} from './collector-utils'

const route = useRoute()
const siteCode = computed(() => route.params.siteCode)

const policyLimit = 20
const loading = ref(true)
const policiesLoading = ref(false)
const error = ref('')
const overview = ref(null)
const activeTab = ref('reports')
const policyPage = ref(1)
const policyOffset = ref(0)

const acting = ref(false)
const starting = ref(false)
const startOpen = ref(false)
const startError = ref('')
const startForm = reactive({ limit: 10, batchId: '' })

const drawerOpen = ref(false)
const drawerLoading = ref(false)
const drawerError = ref('')
const guideData = ref(null)
const drawerSubtitle = ref('')

const notice = ref('')
const noticeTone = ref('ad-success')
let noticeTimer = null
let pollTimer = null
let wasActive = false

const site = computed(() => overview.value?.site || null)
const reports = computed(() => overview.value?.reports || [])
const policies = computed(() => overview.value?.policies || { items: [], total: 0, limit: policyLimit, offset: 0 })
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

function guideStat(run, key) {
  const guide = run?.stats?.guide || {}
  if (guide[key] != null) return formatCount(guide[key])
  if (key === 'total' && run?.indexCount != null) return formatCount(run.indexCount)
  if (key === 'failed' && run?.failedCount != null) return formatCount(run.failedCount)
  return '0'
}

function flash(message, tone = 'success') {
  notice.value = message
  noticeTone.value = tone === 'error' ? 'ad-error' : 'ad-success'
  if (noticeTimer) clearTimeout(noticeTimer)
  noticeTimer = setTimeout(() => { notice.value = '' }, 4000)
}

async function loadOverview(offset = policyOffset.value, silent = false) {
  if (!silent) loading.value = true
  if (!silent) error.value = ''
  try {
    const data = await getAdminSourceOverview(siteCode.value, { policyLimit, policyOffset: offset })
    overview.value = data
    policyOffset.value = offset
    policyPage.value = Math.floor(offset / policyLimit) + 1
    const hasActive = (data.reports || []).some((r) => isActiveStatus(r.status))
    if (wasActive && !hasActive) flash('抓取任务已结束')
    wasActive = hasActive
    syncPolling(hasActive)
  } catch (e) {
    if (!silent) error.value = e?.response?.data?.message || '站点详情加载失败'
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
  startOpen.value = true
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
    await startAdminRun({ siteCode: siteCode.value, limit, batchId: startForm.batchId || null, triggerType: 'MANUAL' })
    startOpen.value = false
    flash('已开始抓取')
    await loadOverview(policyOffset.value, true)
  } catch (e) {
    startError.value = e?.response?.data?.message || '启动抓取失败'
  } finally {
    starting.value = false
  }
}

async function stopRun(id) {
  acting.value = true
  try {
    await stopAdminRun(id)
    flash('已发送停止请求，等待当前条目处理完成')
    await loadOverview(policyOffset.value, true)
  } catch (e) {
    flash(e?.response?.data?.message || '停止抓取失败', 'error')
  } finally {
    acting.value = false
  }
}

async function resumeRun(id) {
  acting.value = true
  try {
    await resumeAdminRun(id)
    flash('已开始续抓')
    await loadOverview(policyOffset.value, true)
  } catch (e) {
    flash(e?.response?.data?.message || '续抓失败', 'error')
  } finally {
    acting.value = false
  }
}

async function openPolicy(row) {
  if (!row?.latestGuideId) return
  drawerOpen.value = true
  drawerLoading.value = true
  drawerError.value = ''
  guideData.value = null
  drawerSubtitle.value = `${row.title} · #${row.latestGuideId}`
  try {
    guideData.value = await getAdminGuide(row.latestGuideId)
  } catch (e) {
    drawerError.value = e?.response?.data?.message || '加载政策详情失败'
  } finally {
    drawerLoading.value = false
  }
}

function resetState() {
  overview.value = null
  policyPage.value = 1
  policyOffset.value = 0
  activeTab.value = 'reports'
  error.value = ''
  wasActive = false
  if (pollTimer) {
    clearInterval(pollTimer)
    pollTimer = null
  }
}

watch(siteCode, () => {
  resetState()
  loadOverview(0)
})

onMounted(() => loadOverview(0))
onBeforeUnmount(() => {
  if (pollTimer) clearInterval(pollTimer)
  if (noticeTimer) clearTimeout(noticeTimer)
})
</script>
