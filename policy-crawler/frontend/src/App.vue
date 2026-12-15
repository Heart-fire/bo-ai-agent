<template>
  <div class="shell">
    <aside class="sidebar">
      <div class="brand">
        <div class="brand-mark">
          <svg viewBox="0 0 24 24" width="20" height="20" fill="none" stroke="currentColor" stroke-width="1.8">
            <path d="M4 6.5 12 3l8 3.5v11L12 21l-8-3.5z" />
            <path d="M12 3v18M4 6.5l8 3.5 8-3.5" />
          </svg>
        </div>
        <div>
          <div class="brand-name">政策采集中枢</div>
          <div class="brand-sub">POLICY CRAWLER HUB</div>
        </div>
      </div>
      <nav class="nav">
        <div class="nav-label">采集管理</div>
        <button class="nav-item" :class="{ active: true }" @click="goSites">
          <span class="nav-dot"></span>政策分类
        </button>
      </nav>
      <div class="sidebar-foot">
        <div class="site-card">
          <div class="site-card-title">已接入站点</div>
          <div class="site-card-name">{{ sites.length }} 个站点</div>
          <div class="site-card-url">{{ siteHosts || '—' }}</div>
          <span class="live-dot"></span><span class="site-card-status">独立抓取库 policy_crawl</span>
        </div>
      </div>
    </aside>

    <div class="workspace">
      <header class="topbar">
        <div class="crumb">
          <span class="crumb-root">政策采集</span>
          <span class="crumb-sep">/</span>
          <button class="crumb-link" @click="goSites">政策分类</button>
          <template v-if="view !== 'sites' && (overview || currentSite)">
            <span class="crumb-sep">/</span>
            <button v-if="view === 'report' && currentSite" class="crumb-link" @click="openSite(currentSite.siteCode)">{{ currentSite.name }}</button>
            <span v-else class="crumb-current">{{ (currentSite && currentSite.name) || overviewSiteCode }}</span>
          </template>
          <template v-if="view === 'report' && selectedRun">
            <span class="crumb-sep">/</span>
            <span class="crumb-current">报告 {{ selectedRun.batchId }}</span>
          </template>
        </div>
        <div class="topbar-right">
          <button class="ghost-btn" @click="refreshCurrent">刷新</button>
        </div>
      </header>

      <main class="content">
        <!-- 1. 首页：政策分类站点表 -->
        <section v-if="view === 'sites'">
          <div class="page-head">
            <div>
              <h1>政策分类</h1>
              <p class="page-sub">共 {{ sites.length }} 个站点，点击「查看」进入站点页面</p>
            </div>
          </div>
          <div class="card table-card">
            <div class="table-wrap">
              <table>
                <thead>
                  <tr>
                    <th style="width:64px">id</th>
                    <th style="width:130px">siteCode</th>
                    <th style="width:200px">站点名称</th>
                    <th>列表入口</th>
                    <th style="width:100px">政策总数</th>
                    <th style="width:90px">操作</th>
                  </tr>
                </thead>
                <tbody>
                  <tr v-for="s in sites" :key="s.siteCode" class="clickable" @click="openSite(s.siteCode)">
                    <td><span class="num">{{ s.id }}</span></td>
                    <td><code class="code-id">{{ s.siteCode }}</code></td>
                    <td class="strong">{{ s.name }}</td>
                    <td><a :href="s.listUrl" target="_blank" rel="noopener" @click.stop>{{ s.listUrl }}</a></td>
                    <td><span class="num">{{ s.policyCount }}</span></td>
                    <td @click.stop><button class="mini-btn" @click="openSite(s.siteCode)">查看</button></td>
                  </tr>
                  <tr v-if="sitesError">
                    <td colspan="6" class="empty-cell">{{ sitesError }}</td>
                  </tr>
                  <tr v-else-if="!sites.length">
                    <td colspan="6" class="empty-cell">{{ sitesLoading ? '正在加载…' : '暂无站点' }}</td>
                  </tr>
                </tbody>
              </table>
            </div>
          </div>
        </section>

        <!-- 2. 站点页：基本信息 JSON + 报告列表 + 政策数据 -->
        <section v-if="view === 'site'">
          <template v-if="overview">
            <div class="page-head">
              <div>
                <h1>{{ overview.site.name }}</h1>
                <p class="page-sub">{{ overview.site.siteCode }} · {{ overview.site.listUrl }}</p>
              </div>
              <div class="head-actions">
                <button class="primary-btn" @click="openStartModal"><span class="plus">+</span> 新建抓取</button>
              </div>
            </div>

            <div class="card block-card">
              <div class="block-head">
                <div class="block-title">基本信息</div>
                <button class="mini-btn" @click="copyJson(overview.site)">复制 JSON</button>
              </div>
              <pre class="json-view">{{ pretty(overview.site) }}</pre>
            </div>

            <div class="card table-card block-card">
              <div class="block-head">
                <div class="block-title">抓取报告</div>
                <span class="table-meta">共 {{ overview.reports.length }} 份</span>
              </div>
              <div class="table-wrap">
                <table>
                  <thead>
                    <tr>
                      <th style="width:64px">报告ID</th>
                      <th>批次（版本）</th>
                      <th>对比批次</th>
                      <th style="width:150px">开始时间</th>
                      <th style="width:96px">状态</th>
                      <th style="width:64px">总数</th>
                      <th style="width:64px">新增</th>
                      <th style="width:64px">变更</th>
                      <th style="width:64px">未变</th>
                      <th style="width:64px">失败</th>
                      <th style="width:96px">操作</th>
                    </tr>
                  </thead>
                  <tbody>
                    <tr v-for="r in overview.reports" :key="r.id" class="clickable" @click="openReport(r.id)">
                      <td><span class="num">{{ r.id }}</span></td>
                      <td class="batch-name">{{ r.batchId }}</td>
                      <td class="small">{{ r.compareBatchId || '—' }}</td>
                      <td class="small">{{ fmtTime(r.startedAt || r.createdAt) }}</td>
                      <td><span class="pill" :class="statusClass(r.status)"><span class="dot"></span>{{ r.status }}</span></td>
                      <td><span class="num">{{ r.stats.guide.total }}</span></td>
                      <td><span class="num">{{ r.stats.guide.new }}</span></td>
                      <td><span class="num">{{ r.stats.guide.changed }}</span></td>
                      <td><span class="num">{{ r.stats.guide.unchanged }}</span></td>
                      <td><span class="num">{{ r.stats.guide.failed }}</span></td>
                      <td @click.stop><button class="mini-btn" @click="openReport(r.id)">查看报告</button></td>
                    </tr>
                    <tr v-if="!overview.reports.length">
                      <td colspan="11" class="empty-cell">暂无抓取报告，点击右上角「新建抓取」开始</td>
                    </tr>
                  </tbody>
                </table>
              </div>
            </div>

            <div class="card table-card block-card">
              <div class="block-head">
                <div class="block-title">政策数据</div>
                <span class="table-meta">共 {{ overview.policies.total }} 条</span>
              </div>
              <div class="table-wrap">
                <table>
                  <thead>
                    <tr>
                      <th style="width:64px">ID</th>
                      <th style="width:120px">externalId</th>
                      <th>标题</th>
                      <th style="width:110px">发布日期</th>
                      <th style="width:96px">最近变更</th>
                      <th style="width:90px">最近批次</th>
                      <th style="width:100px">操作</th>
                    </tr>
                  </thead>
                  <tbody>
                    <tr v-for="p in overview.policies.items" :key="p.id">
                      <td><span class="num">{{ p.id }}</span></td>
                      <td><code class="code-id">{{ p.externalId }}</code></td>
                      <td>
                        <div class="guide-title">{{ p.title }}</div>
                        <div class="muted small">{{ p.documentNo || '—' }}</div>
                      </td>
                      <td class="small">{{ p.publishTime || '—' }}</td>
                      <td>
                        <span class="change-tag" :class="changeClass(p.latestChangeType)">{{ changeLabel(p.latestChangeType) }}</span>
                      </td>
                      <td><span class="num">{{ p.latestRunId }}</span></td>
                      <td><button class="mini-btn" @click="openGuide(p.latestGuideId)">查看 JSON</button></td>
                    </tr>
                    <tr v-if="!overview.policies.items.length">
                      <td colspan="7" class="empty-cell">暂无政策数据</td>
                    </tr>
                  </tbody>
                </table>
              </div>
              <div class="pager" v-if="overview.policies.total > policyLimit">
                <button class="ghost-btn" :disabled="policyOffset === 0" @click="prevPolicies">上一页</button>
                <span class="muted small">第 {{ policyOffset / policyLimit + 1 }} / {{ Math.max(1, Math.ceil(overview.policies.total / policyLimit)) }} 页</span>
                <button class="ghost-btn" :disabled="policyOffset + policyLimit >= overview.policies.total" @click="nextPolicies">下一页</button>
              </div>
            </div>
          </template>
          <div v-else-if="!pageError" class="empty-cell">正在加载…</div>
          <div v-if="pageError" class="error-box">{{ pageError }}</div>
        </section>

        <!-- 3. 报告详情页 -->
        <section v-if="view === 'report'">
          <template v-if="selectedRun">
            <div class="page-head">
              <div>
                <h1>抓取报告</h1>
                <p class="page-sub">{{ selectedRun.stats.guide.total }} 条数据 · 新增 {{ selectedRun.stats.guide.new }} · 变更 {{ selectedRun.stats.guide.changed }} · 未变 {{ selectedRun.stats.guide.unchanged }} · 失败 {{ selectedRun.stats.guide.failed }}</p>
              </div>
              <div class="head-actions">
                <button v-if="isActive(selectedRun.status)" class="ghost-btn danger-text" @click="stopRun(selectedRun.id)">停止</button>
                <button v-if="canResume(selectedRun.status)" class="ghost-btn teal-text" @click="resumeRun(selectedRun.id)">续抓</button>
              </div>
            </div>

            <div class="report-meta">
              <span><label>站点</label>{{ runSiteName(selectedRun.siteCode) }}</span>
              <span><label>版本</label>{{ selectedRun.batchId }}</span>
              <span><label>对比版本</label>{{ selectedRun.compareBatchId || '—' }}</span>
              <span><label>开始时间</label>{{ fmtTime(selectedRun.startedAt || selectedRun.createdAt) }}</span>
              <span><label>状态</label>{{ selectedRun.status }}</span>
            </div>

            <div class="card report-card">
              <div class="block-title">报告详情</div>
              <table class="report-table">
                <tbody>
                  <tr>
                    <td class="report-group">root</td>
                    <td>总数</td>
                    <td class="num">{{ selectedRun.stats.root.total }}</td>
                  </tr>
                  <tr>
                    <td class="report-group" rowspan="4">index</td>
                    <td>总数</td>
                    <td class="num">{{ selectedRun.stats.index.total }}</td>
                  </tr>
                  <tr><td>失败个数</td><td class="num">{{ selectedRun.stats.index.failed }}</td></tr>
                  <tr><td>忽略个数</td><td class="num">{{ selectedRun.stats.index.ignored }}</td></tr>
                  <tr><td>处理个数</td><td class="num">{{ selectedRun.stats.index.processed }}</td></tr>
                  <tr>
                    <td class="report-group" rowspan="6">guide</td>
                    <td>总数</td>
                    <td class="num">{{ selectedRun.stats.guide.total }}</td>
                  </tr>
                  <tr><td>成功个数</td><td class="num">{{ selectedRun.stats.guide.success }}</td></tr>
                  <tr><td>失败个数</td><td class="num">{{ selectedRun.stats.guide.failed }}</td></tr>
                  <tr><td>新增个数</td><td class="num">{{ selectedRun.stats.guide.new }}</td></tr>
                  <tr><td>变更个数</td><td class="num">{{ selectedRun.stats.guide.changed }}</td></tr>
                  <tr><td>未变个数</td><td class="num">{{ selectedRun.stats.guide.unchanged }}</td></tr>
                  <tr>
                    <td class="report-group" rowspan="4">attachment</td>
                    <td>总数</td>
                    <td class="num">{{ selectedRun.stats.attachment.total }}</td>
                  </tr>
                  <tr><td>不同附件个数</td><td class="num">{{ selectedRun.stats.attachment.distinct }}</td></tr>
                  <tr><td>下载成功</td><td class="num">{{ selectedRun.stats.attachment.success }}</td></tr>
                  <tr><td>下载失败</td><td class="num">{{ selectedRun.stats.attachment.failed }}</td></tr>
                </tbody>
              </table>
            </div>

            <div class="card block-card">
              <div class="block-head">
                <div class="block-title">报告原始 JSON</div>
                <button class="mini-btn" @click="copyJson(selectedRun)">复制 JSON</button>
              </div>
              <div class="json-details">
                <details>
                  <summary>展开 / 收起</summary>
                  <pre class="json-view json-tall">{{ pretty(selectedRun) }}</pre>
                </details>
              </div>
            </div>

            <div class="card table-card block-card">
              <div class="block-head">
                <div class="block-title">数据明细</div>
                <span class="table-meta">共 {{ reportGuideTotal }} 条</span>
              </div>
              <div class="table-wrap">
                <table>
                  <thead>
                    <tr>
                      <th style="width:64px">ID</th>
                      <th style="width:120px">externalId</th>
                      <th>标题</th>
                      <th style="width:110px">发布日期</th>
                      <th style="width:96px">变更类型</th>
                      <th style="width:64px">附件</th>
                      <th style="width:100px">操作</th>
                    </tr>
                  </thead>
                  <tbody>
                    <tr v-for="g in reportGuides" :key="g.id" class="clickable" @click="openGuide(g.id)">
                      <td><span class="num">{{ g.id }}</span></td>
                      <td><code class="code-id">{{ g.externalId || '—' }}</code></td>
                      <td>
                        <div class="guide-title">{{ g.title }}</div>
                        <div class="muted small">{{ (g.issuingOrgans || []).join('、') || '—' }}</div>
                      </td>
                      <td class="small">{{ g.publishTime || '—' }}</td>
                      <td>
                        <span class="change-tag" :class="changeClass(g.changeType)">{{ changeLabel(g.changeType) }}</span>
                      </td>
                      <td><span class="num">{{ (g.attachmentInfo || []).length }}</span></td>
                      <td @click.stop><button class="mini-btn" @click="openGuide(g.id)">查看 JSON</button></td>
                    </tr>
                    <tr v-if="!reportGuides.length">
                      <td colspan="7" class="empty-cell">{{ reportGuidesLoading ? '正在加载…' : '暂无数据明细' }}</td>
                    </tr>
                  </tbody>
                </table>
              </div>
              <div class="pager" v-if="reportGuideTotal > reportGuideLimit">
                <button class="ghost-btn" :disabled="reportGuideOffset === 0" @click="prevReportGuides">上一页</button>
                <span class="muted small">第 {{ reportGuideOffset / reportGuideLimit + 1 }} / {{ Math.max(1, Math.ceil(reportGuideTotal / reportGuideLimit)) }} 页</span>
                <button class="ghost-btn" :disabled="reportGuideOffset + reportGuideLimit >= reportGuideTotal" @click="nextReportGuides">下一页</button>
              </div>
            </div>
          </template>
          <div v-else-if="!pageError" class="empty-cell">正在加载…</div>
          <div v-if="pageError" class="error-box">{{ pageError }}</div>
        </section>
      </main>
    </div>

    <!-- 新建抓取弹窗 -->
    <div v-if="showStartModal" class="modal-mask" @click.self="showStartModal = false">
      <div class="modal">
        <div class="modal-head">
          <div>
            <h2>新建抓取</h2>
            <p class="muted small">从站点列表抓取最新政策，正文与附件写入对象存储</p>
          </div>
          <button class="icon-close" @click="showStartModal = false">×</button>
        </div>
        <div class="modal-body">
          <label class="form-item">
            <span>抓取站点</span>
            <select v-model="startForm.siteCode" class="input">
              <option v-for="site in sites" :key="site.siteCode" :value="site.siteCode">{{ site.name }}（{{ site.siteCode }}）</option>
            </select>
          </label>
          <label class="form-item">
            <span>抓取数量</span>
            <input v-model.number="startForm.limit" class="input" type="number" min="1" max="10000" />
            <small class="muted">建议试点先填 10，确认无误后再跑 100 或更大批次</small>
          </label>
          <label class="form-item">
            <span>批次号（可选）</span>
            <input v-model.trim="startForm.batchId" class="input" placeholder="留空自动生成，如 bj-20261215-213000" />
          </label>
          <div class="tip-box">
            <b>说明</b>：按北京列表接口翻页获取最新条目；同一站点同时只允许一个运行中的任务；重复抓到的政策会自动判定为「新增 / 变更 / 未变」。
          </div>
          <div v-if="startError" class="error-box">{{ startError }}</div>
        </div>
        <div class="modal-foot">
          <button class="ghost-btn" @click="showStartModal = false">取消</button>
          <button class="primary-btn" :disabled="starting" @click="submitStart">{{ starting ? '提交中…' : '开始抓取' }}</button>
        </div>
      </div>
    </div>

    <!-- JSON 详情抽屉 -->
    <div v-if="drawerOpen" class="drawer-mask" @click.self="closeDrawer">
      <aside class="drawer">
        <div class="drawer-head">
          <div>
            <div class="drawer-kicker">JSON 详情</div>
            <h2>政策内容</h2>
            <div v-if="selectedGuide" class="muted small">{{ selectedGuide.id }} · {{ selectedGuide.title }}</div>
          </div>
          <div class="drawer-head-actions">
            <button v-if="selectedGuide" class="mini-btn" @click="copyJson(selectedGuide)">复制 JSON</button>
            <button class="icon-close" @click="closeDrawer">×</button>
          </div>
        </div>
        <div class="drawer-body">
          <div v-if="drawerLoading" class="empty-cell">正在加载…</div>
          <div v-if="drawerError" class="error-box">{{ drawerError }}</div>
          <pre v-if="selectedGuide" class="json-view json-tall">{{ pretty(selectedGuide) }}</pre>
        </div>
      </aside>
    </div>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'

const API = '/api/collector'
const policyLimit = 20
const reportGuideLimit = 50

const view = ref('sites')
const pageLoading = ref(false)
const pageError = ref('')

const sites = ref([])
const sitesLoading = ref(false)
const sitesError = ref('')

const overview = ref(null)
const overviewSiteCode = ref('')
const policyOffset = ref(0)
let overviewTimer = null

const selectedRun = ref(null)
const selectedRunId = ref(null)
const reportGuides = ref([])
const reportGuideTotal = ref(0)
const reportGuideOffset = ref(0)
const reportGuidesLoading = ref(false)
let reportTimer = null

const drawerOpen = ref(false)
const drawerLoading = ref(false)
const drawerError = ref('')
const selectedGuide = ref(null)

const showStartModal = ref(false)
const starting = ref(false)
const startError = ref('')
const startForm = reactive({ siteCode: 'bjpolicy', limit: 100, batchId: '' })

const statusLabels = {
  PENDING: '等待中', RUNNING: '运行中', SUCCESS: '成功', PARTIAL: '部分成功', FAILED: '失败', STOPPED: '已停止'
}
const changeLabels = { NEW: '新增', CHANGED: '变更', UNCHANGED: '未变' }

const siteHosts = computed(() => sites.value.map(s => { try { return new URL(s.listUrl).host } catch { return s.siteCode } }).join(' · '))
const currentSite = computed(() => {
  if (overview.value && overview.value.site) return overview.value.site
  if (selectedRun.value) return sites.value.find(s => s.siteCode === selectedRun.value.siteCode) || null
  return sites.value.find(s => s.siteCode === overviewSiteCode.value) || null
})

function pretty(obj) { return JSON.stringify(obj, null, 2) }
function fmtTime(v) {
  if (!v) return '—'
  const d = new Date(v)
  return Number.isNaN(d.getTime()) ? v : d.toLocaleString('zh-CN', { hour12: false })
}
function isActive(status) { return status === 'PENDING' || status === 'RUNNING' }
function canResume(status) { return ['PARTIAL', 'FAILED', 'STOPPED'].includes(status) }
function statusClass(status) {
  if (status === 'SUCCESS') return 'pill-green'
  if (status === 'RUNNING' || status === 'PENDING') return 'pill-amber'
  if (status === 'FAILED') return 'pill-red'
  return 'pill-slate'
}
function changeLabel(v) { return changeLabels[v] || '—' }
function changeClass(v) {
  if (v === 'NEW') return 'change-new'
  if (v === 'CHANGED') return 'change-changed'
  if (v === 'UNCHANGED') return 'change-unchanged'
  return 'change-empty'
}
function runSiteName(siteCode) {
  const s = sites.value.find(x => x.siteCode === siteCode)
  return s ? s.name : siteCode
}
async function api(path, options) {
  const resp = await fetch(API + path, options)
  const data = await resp.json().catch(() => ({}))
  if (!resp.ok) throw new Error(data.message || `请求失败 (${resp.status})`)
  return data
}
async function copyJson(obj) {
  const text = typeof obj === 'string' ? obj : pretty(obj)
  try {
    await navigator.clipboard.writeText(text)
  } catch (e) {
    const ta = document.createElement('textarea')
    ta.value = text
    document.body.appendChild(ta)
    ta.select()
    document.execCommand('copy')
    document.body.removeChild(ta)
  }
}

function clearTimers() {
  clearTimeout(overviewTimer)
  clearTimeout(reportTimer)
}

async function loadSites() {
  sitesLoading.value = true
  sitesError.value = ''
  try {
    const data = await api('/sites')
    sites.value = Array.isArray(data) ? data : []
  } catch (e) {
    sitesError.value = e.message
  } finally {
    sitesLoading.value = false
  }
}

function goSites() {
  clearTimers()
  view.value = 'sites'
  selectedRun.value = null
  selectedRunId.value = null
  pageError.value = ''
  loadSites()
}

async function openSite(siteCode) {
  clearTimers()
  pageError.value = ''
  view.value = 'site'
  overviewSiteCode.value = siteCode
  overview.value = null
  policyOffset.value = 0
  await loadOverview()
}

async function loadOverview(silent = false) {
  if (!silent) pageLoading.value = true
  pageError.value = ''
  try {
    const data = await api(`/sites/${encodeURIComponent(overviewSiteCode.value)}/overview?policyLimit=${policyLimit}&policyOffset=${policyOffset.value}`)
    overview.value = data
    clearTimeout(overviewTimer)
    if ((data.reports || []).some(r => isActive(r.status))) {
      overviewTimer = setTimeout(() => {
        if (view.value === 'site') loadOverview(true)
      }, 3000)
    }
  } catch (e) {
    pageError.value = e.message
  } finally {
    pageLoading.value = false
  }
}
function prevPolicies() {
  if (policyOffset.value >= policyLimit) {
    policyOffset.value -= policyLimit
    loadOverview()
  }
}
function nextPolicies() {
  const total = overview.value?.policies?.total || 0
  if (policyOffset.value + policyLimit < total) {
    policyOffset.value += policyLimit
    loadOverview()
  }
}

async function openReport(runId) {
  clearTimers()
  pageError.value = ''
  view.value = 'report'
  selectedRunId.value = runId
  selectedRun.value = null
  reportGuideOffset.value = 0
  reportGuides.value = []
  reportGuideTotal.value = 0
  await Promise.all([loadReport(), loadReportGuides()])
}

async function loadReport(silent = false) {
  if (!selectedRunId.value) return
  if (!silent) pageLoading.value = true
  pageError.value = ''
  try {
    const data = await api('/runs/' + selectedRunId.value)
    selectedRun.value = data
    clearTimeout(reportTimer)
    if (isActive(data.status)) {
      reportTimer = setTimeout(async () => {
        if (view.value !== 'report' || selectedRunId.value !== data.id) return
        await Promise.all([loadReport(true), loadReportGuides(true)])
      }, 2000)
    }
  } catch (e) {
    pageError.value = e.message
  } finally {
    pageLoading.value = false
  }
}

async function loadReportGuides(silent = false) {
  if (!selectedRunId.value) return
  if (!silent) reportGuidesLoading.value = true
  try {
    const params = new URLSearchParams({
      runId: String(selectedRunId.value),
      limit: String(reportGuideLimit),
      offset: String(reportGuideOffset.value)
    })
    const data = await api('/guides?' + params.toString())
    reportGuides.value = data.items || []
    reportGuideTotal.value = data.total || 0
  } catch (e) {
    if (!silent) pageError.value = e.message
  } finally {
    reportGuidesLoading.value = false
  }
}
function prevReportGuides() {
  if (reportGuideOffset.value >= reportGuideLimit) {
    reportGuideOffset.value -= reportGuideLimit
    loadReportGuides()
  }
}
function nextReportGuides() {
  if (reportGuideOffset.value + reportGuideLimit < reportGuideTotal.value) {
    reportGuideOffset.value += reportGuideLimit
    loadReportGuides()
  }
}

async function stopRun(id) {
  try {
    await api(`/runs/${id}/stop`, { method: 'POST' })
    await loadReport(true)
  } catch (e) { alert(e.message) }
}
async function resumeRun(id) {
  try {
    await api(`/runs/${id}/resume`, { method: 'POST' })
    await loadReport(true)
  } catch (e) { alert(e.message) }
}

function openStartModal() {
  startError.value = ''
  startForm.siteCode = (overview.value && overview.value.site && overview.value.site.siteCode) ||
    (sites.value[0] && sites.value[0].siteCode) || 'bjpolicy'
  startForm.limit = 100
  startForm.batchId = ''
  showStartModal.value = true
}
async function submitStart() {
  if (starting.value) return
  starting.value = true
  startError.value = ''
  try {
    const limit = Number(startForm.limit)
    if (!limit || limit < 1 || limit > 10000) throw new Error('抓取数量需为 1 至 10000')
    const run = await api('/runs', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ siteCode: startForm.siteCode, limit, batchId: startForm.batchId || null, triggerType: 'API' })
    })
    showStartModal.value = false
    await openReport(run.id)
  } catch (e) {
    startError.value = e.message
  } finally {
    starting.value = false
  }
}

async function openGuide(id) {
  if (!id) return
  drawerOpen.value = true
  drawerError.value = ''
  selectedGuide.value = null
  drawerLoading.value = true
  try {
    selectedGuide.value = await api('/guides/' + id)
  } catch (e) {
    drawerError.value = e.message
  } finally {
    drawerLoading.value = false
  }
}
function closeDrawer() {
  drawerOpen.value = false
  selectedGuide.value = null
  drawerError.value = ''
}

function refreshCurrent() {
  if (view.value === 'sites') loadSites()
  else if (view.value === 'site') loadOverview()
  else if (view.value === 'report') { loadReport(); loadReportGuides() }
}

onMounted(loadSites)
onBeforeUnmount(clearTimers)
</script>
