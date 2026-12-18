<template>
  <div class="policy-snapshots">
    <ElRow :gutter="20" class="flex">
      <ElCol v-for="card in cards" :key="card.label" :xs="12" :lg="6">
        <div class="art-card flex flex-col justify-center h-32 px-5 mb-5 max-sm:mb-4">
          <span class="text-g-700 text-sm">{{ card.label }}</span>
          <div class="text-[24px] font-medium mt-1.5 text-g-900">{{ card.value }}</div>
          <div class="text-xs text-g-600 mt-1">{{ card.sub }}</div>
        </div>
      </ElCol>
    </ElRow>

    <div class="art-card p-5">
      <div class="flex flex-wrap items-center justify-between gap-3 mb-4">
        <div>
          <h3 class="text-base font-semibold text-g-900 m-0">入库快照</h3>
          <p class="text-xs text-g-600 mt-1 mb-0">按批次分页查看采集观察记录；快照 = 页面原始 HTML + 观察元数据（标题/文号/日期/效力/URL）+ 关联附件，不包含正文派生物</p>
        </div>
        <ElButton :loading="loading" @click="loadAll">刷新</ElButton>
      </div>
      <ArtSearchBar v-model="filters" :items="searchItems" :show-expand="false" @search="search" @reset="reset" />

      <div v-loading="loading" class="min-h-30">
        <div v-for="item in items" :key="item.id" class="snap-row" @click="openDetail(item)">
          <div class="min-w-0 flex-1">
            <div class="text-sm font-medium text-g-900 truncate" :title="item.title">{{ item.title || '（无标题）' }}</div>
            <div class="flex flex-wrap items-center gap-2 mt-1 text-xs text-g-600">
              <ElTag size="small" :type="statusTagType(item.status)">{{ statusLabel(item.status) }}</ElTag>
              <span>{{ item.sourceId }} · {{ item.batchId }}</span>
              <span v-if="item.attachmentCount">· 附件 {{ item.attachmentCount }}</span>
            </div>
          </div>
          <div class="flex items-center gap-3 shrink-0">
            <span class="text-xs text-g-500">{{ formatTime(item.observedAt) }}</span>
            <ElButton size="small" @click.stop="openDetail(item)">详情</ElButton>
          </div>
        </div>
        <p v-if="!loading && !items.length" class="text-center text-xs text-g-500 py-8">没有匹配的采集快照</p>
      </div>
      <div class="flex justify-end mt-4">
        <ElPagination v-model:current-page="page" :page-size="pageSize" :total="total" layout="total, prev, pager, next" background @current-change="loadList" />
      </div>
    </div>

    <ElDialog v-model="detailOpen" :title="detail?.title || '快照详情'" width="min(760px, 94vw)" append-to-body>
      <div v-loading="detailLoading" class="max-h-[65vh] overflow-y-auto pr-1">
        <template v-if="detail">
          <p class="text-xs text-g-700 m-0 mb-1">页面：<a class="text-theme" :href="detail.pageUrl" target="_blank" rel="noopener noreferrer">{{ detail.pageUrl }} ↗</a></p>
          <p class="text-xs text-g-600 m-0 mb-1">观察时间：{{ formatTime(detail.observedAt) }} · 存储位置：{{ detail.datasetRoot || '—' }}</p>
          <p v-if="detail.errorMessage" class="text-xs text-orange-600 mb-2">{{ detail.errorMessage }}</p>

          <h4 class="text-sm font-semibold text-g-900 mt-4 mb-2">页面原件</h4>
          <div v-if="detail.origin" class="res-row">
            <div class="min-w-0">
              <div class="text-xs text-g-700 truncate" :title="detail.origin.key">{{ detail.origin.key || '—' }}</div>
              <div class="text-xs text-g-600">{{ detail.origin.contentType || '未知类型' }} · {{ formatBytes(detail.origin.size) }}</div>
            </div>
            <div class="flex gap-3 shrink-0 text-xs">
              <template v-if="detail.origin.available">
                <a class="text-theme" :href="'/api' + detail.origin.downloadUrl" target="_blank" rel="noopener noreferrer">查看</a>
                <a class="text-theme" :href="'/api' + detail.origin.downloadUrl + '&download=true'">下载</a>
              </template>
              <span v-else class="text-g-500">文件不存在或未迁移</span>
            </div>
          </div>
          <p v-else class="text-xs text-g-600">暂无页面原件信息</p>

          <h4 class="text-sm font-semibold text-g-900 mt-4 mb-2">附件（{{ (detail.attachments || []).length }}）</h4>
          <div v-for="(att, idx) in detail.attachments || []" :key="att.url + idx" class="res-row">
            <div class="min-w-0">
              <div class="text-xs font-medium text-g-900 truncate" :title="att.anchorText || att.url">{{ att.anchorText || att.url }}</div>
              <div class="text-xs text-g-600">
                {{ att.mimeType || att.contentType || '未知类型' }} · {{ formatBytes(att.size || 0) }} ·
                <ElTag size="small" :type="statusTagType(att.parseStatus)">{{ statusLabel(att.parseStatus || 'PENDING') }}</ElTag>
              </div>
              <a class="text-xs text-theme break-all" :href="att.url" target="_blank" rel="noopener noreferrer">{{ att.url }} ↗</a>
              <p v-if="att.errorMessage" class="text-xs text-orange-600 m-0 mt-1">{{ att.errorMessage }}</p>
            </div>
            <div class="flex flex-col items-end gap-1 shrink-0 text-xs">
              <template v-if="att.available && att.downloadUrl">
                <a class="text-theme" :href="'/api' + att.downloadUrl" target="_blank" rel="noopener noreferrer">查看</a>
                <a class="text-theme" :href="'/api' + att.downloadUrl + '&download=true'">下载</a>
              </template>
              <span v-else class="text-g-500">原件缺失</span>
              <a v-if="att.markdownUrl" class="text-theme" :href="'/api' + att.markdownUrl" target="_blank" rel="noopener noreferrer">解析文本</a>
            </div>
          </div>
          <p v-if="!(detail.attachments || []).length" class="text-xs text-g-600">本快照没有附件</p>
        </template>
      </div>
    </ElDialog>
  </div>
</template>

<script setup lang="ts">
  import { ElMessage } from 'element-plus'
  import ArtSearchBar from '@/components/core/forms/art-search-bar/index.vue'
  import { fetchAdminSnapshotDetail, fetchAdminSnapshots, fetchAdminSnapshotSummary } from '@/api/policy'

  defineOptions({ name: 'PolicySnapshots' })

  const STATUS_OPTIONS = ['INDEXED', 'PARSED', 'REJECTED', 'DEFERRED', 'FETCH_FAILED']
  const pageSize = 15
  const page = ref(1)
  const total = ref(0)
  const items = ref<any[]>([])
  const summary = ref<any>({})
  const loading = ref(false)
  const filters = reactive<Record<string, any>>({ status: '', q: '' })
  const searchItems = computed(() => [
    {
      label: '状态',
      key: 'status',
      type: 'select',
      props: {
        placeholder: '全部状态',
        clearable: true,
        options: [{ label: '全部状态', value: '' }, ...STATUS_OPTIONS.map((v) => ({ label: statusLabel(v), value: v }))]
      }
    },
    { label: '关键词', key: 'q', type: 'input', props: { placeholder: '搜索标题 / 批次号 / 地址 / 来源', clearable: true } }
  ])
  const detailOpen = ref(false)
  const detailLoading = ref(false)
  const detail = ref<any>(null)

  const counts = computed(() => summary.value?.counts || {})
  const attStatus = computed(() => counts.value?.attachmentStatus || {})
  const cards = computed(() => [
    { label: '采集快照总数', value: formatNum(counts.value.captures), sub: `最近观察 ${formatTime(summary.value?.latestObservedAt)}` },
    { label: '涉及批次', value: formatNum(counts.value.batches), sub: `来源 ${formatNum(counts.value.sources)} 个` },
    { label: '附件总数', value: formatNum(counts.value.attachments), sub: `已索引 ${formatNum(attStatus.value.INDEXED)} · 已解析 ${formatNum(attStatus.value.PARSED)}` },
    { label: '快照状态分布', value: formatNum(counts.value.byStatus?.INDEXED), sub: `已入库 · 其他状态 ${formatNum((counts.value.byStatus?.PARSED || 0) + (counts.value.byStatus?.DEFERRED || 0) + (counts.value.byStatus?.REJECTED || 0))}` }
  ])

  const statusLabels: Record<string, string> = {
    INDEXED: '已入库', PARSED: '已解析', REJECTED: '已拒绝', DEFERRED: '待解析', FETCH_FAILED: '抓取失败', PENDING: '待处理',
    NEEDS_EXTERNAL_PARSE: '待外部解析', FAILED: '失败'
  }
  const statusLabel = (s: string) => statusLabels[s] || s || '未知'
  const statusTagType = (s: string) => (s === 'INDEXED' ? 'success' : s === 'PARSED' ? '' : s === 'PENDING' ? 'info' : s === 'DEFERRED' || s === 'NEEDS_EXTERNAL_PARSE' ? 'warning' : 'danger')
  const formatNum = (v: any) => Number(v || 0).toLocaleString('zh-CN')
  const formatBytes = (v: any) => {
    const n = Number(v || 0)
    if (n < 1024) return `${n} B`
    if (n < 1024 * 1024) return `${(n / 1024).toFixed(1)} KB`
    return `${(n / 1024 / 1024).toFixed(2)} MB`
  }
  const formatTime = (v: any) => {
    if (!v) return '—'
    const d = new Date(v)
    return Number.isNaN(d.getTime()) ? String(v) : d.toLocaleString('zh-CN')
  }

  const loadSummary = async () => {
    try { summary.value = await fetchAdminSnapshotSummary() } catch (e: any) { ElMessage.error(e?.message || '加载快照概览失败') }
  }
  const loadList = async () => {
    loading.value = true
    try {
      const data = await fetchAdminSnapshots({ q: filters.q || undefined, status: filters.status || undefined, limit: pageSize, offset: (page.value - 1) * pageSize })
      items.value = data?.items || []
      total.value = Number(data?.total || 0)
    } catch (e: any) { ElMessage.error(e?.message || '加载快照失败') } finally { loading.value = false }
  }
  const loadAll = async () => { await Promise.all([loadSummary(), loadList()]) }
  const search = () => { page.value = 1; loadList() }
  const reset = () => { page.value = 1; loadList() }
  const openDetail = async (row: any) => {
    detailOpen.value = true
    detailLoading.value = true
    detail.value = { ...row, attachments: [] }
    try { detail.value = await fetchAdminSnapshotDetail(row.id) } catch (e: any) { ElMessage.error(e?.message || '加载快照详情失败') } finally { detailLoading.value = false }
  }
  onMounted(loadAll)
</script>

<style scoped lang="scss">
  .snap-row { display: flex; justify-content: space-between; align-items: center; gap: 12px; padding: 12px 4px; border-bottom: 1px solid var(--art-gray-200, #eef0f4); cursor: pointer; }
  .snap-row:hover { background: var(--art-gray-50, #f8fafc); }
  .res-row { display: flex; justify-content: space-between; gap: 12px; padding: 10px 12px; border: 1px solid var(--art-gray-200, #e5e9f1); border-radius: 10px; margin-bottom: 8px; background: var(--art-gray-50, #fafbfd); }
</style>
