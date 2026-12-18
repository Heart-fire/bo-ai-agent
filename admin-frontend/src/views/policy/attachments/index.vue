<template>
  <div class="policy-attachments">
    <ElRow :gutter="20" class="flex">
      <ElCol v-for="card in cards" :key="card.label" :xs="12" :sm="8" :lg="4">
        <div class="art-card flex flex-col justify-center h-32 px-5 mb-5 max-sm:mb-4">
          <span class="text-g-700 text-sm">{{ card.label }}</span>
          <div class="text-[24px] font-medium mt-1.5 text-g-900">{{ card.value }}</div>
          <div class="text-xs text-g-600 mt-1">{{ card.sub }}</div>
        </div>
      </ElCol>
    </ElRow>

    <div class="art-card p-5 mb-5">
      <div class="flex flex-wrap items-center gap-3 mb-4">
        <h3 class="text-base font-semibold text-g-900 m-0">附件解析</h3>
        <span class="text-xs text-g-600">独立附件解析服务自动领取任务入库（只解析，向量化由站点页的「开始向量导入」统一处理）</span>
      </div>
      <ArtSearchBar
        v-model="filters"
        :items="searchItems"
        :show-expand="false"
        @search="search"
        @reset="handleReset"
      />
      <ElTable :data="items" v-loading="loading" stripe style="width: 100%">
        <ElTableColumn label="所属政策" min-width="240" show-overflow-tooltip>
          <template #default="{ row }">
            <div class="text-g-900">{{ row.parentTitle || '（无标题）' }}</div>
            <div class="text-xs text-g-600">{{ siteName(row.sourceId) }}<template v-if="row.batchId"> · {{ row.batchId }}</template></div>
          </template>
        </ElTableColumn>
        <ElTableColumn label="附件" min-width="220" show-overflow-tooltip>
          <template #default="{ row }">
            <div>{{ row.anchorText || fileName(row.url) }}</div>
            <a class="text-xs text-theme" :href="row.url" target="_blank" rel="noopener noreferrer">{{ row.url }}</a>
          </template>
        </ElTableColumn>
        <ElTableColumn label="类型" width="86">
          <template #default="{ row }">{{ shortType(row.mimeType || row.contentType) }}</template>
        </ElTableColumn>
        <ElTableColumn label="大小" width="96">
          <template #default="{ row }">{{ formatBytes(row.sizeBytes) }}</template>
        </ElTableColumn>
        <ElTableColumn label="解析状态" width="110">
          <template #default="{ row }">
            <ElTag size="small" :type="statusTagType(row.status)" :title="row.errorMessage || ''">{{ statusLabel(row.status) }}</ElTag>
          </template>
        </ElTableColumn>
        <ElTableColumn label="配方 / 更新时间" min-width="170">
          <template #default="{ row }">
            <div class="text-xs text-g-700">{{ row.parserRecipe || '—' }}</div>
            <div class="text-xs text-g-600">{{ formatTime(row.updatedAt) }}</div>
          </template>
        </ElTableColumn>
        <ElTableColumn label="操作" width="100" fixed="right">
          <template #default="{ row }">
            <a v-if="row.downloadUrl" class="text-theme" :href="'/api' + row.downloadUrl" target="_blank" rel="noopener noreferrer">查看原件</a>
            <span v-else class="text-g-500">无原件</span>
          </template>
        </ElTableColumn>
      </ElTable>
      <div class="flex justify-end mt-4">
        <ElPagination
          v-model:current-page="page"
          :page-size="pageSize"
          :total="total"
          layout="total, prev, pager, next"
          background
          @current-change="loadList"
        />
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
  import { ElMessage } from 'element-plus'
  import ArtSearchBar from '@/components/core/forms/art-search-bar/index.vue'
  import { fetchAdminAttachments, fetchAdminAttachmentSummary, fetchAdminSources } from '@/api/policy'

  defineOptions({ name: 'PolicyAttachments' })

  const STATUS_OPTIONS = ['PENDING', 'PARSED', 'INDEXED', 'NEEDS_EXTERNAL_PARSE', 'REJECTED', 'FAILED']
  const pageSize = 15
  const page = ref(1)
  const total = ref(0)
  const items = ref<any[]>([])
  const summary = ref<any>({})
  const sites = ref<any[]>([])
  const loading = ref(false)
  const filters = reactive<Record<string, any>>({ site: '', status: '', q: '' })

  const searchItems = computed(() => [
    {
      label: '站点',
      key: 'site',
      type: 'select',
      props: {
        placeholder: '全部站点',
        clearable: true,
        options: [
          { label: '全部站点', value: '' },
          ...sites.value.map((s) => ({ label: `${s.name}（已收录 ${s.policyCount || 0} 篇）`, value: s.siteCode }))
        ]
      }
    },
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
    {
      label: '关键词',
      key: 'q',
      type: 'input',
      props: { placeholder: '搜索附件名 / 所属政策 / 地址 / 解析配方', clearable: true }
    }
  ])

  const counts = computed(() => summary.value?.counts || {})
  const taskStatus = computed(() => counts.value?.taskStatus || {})
  const statusCount = (s: string) => Number(counts.value?.byStatus?.[s] || 0)
  const cards = computed(() => [
    { label: '附件总数', value: formatNum(counts.value.total), sub: `共 ${formatBytes(counts.value.totalBytes)}` },
    { label: '待解析', value: formatNum(statusCount('PENDING')), sub: '等待解析服务领取' },
    { label: '已解析待向量', value: formatNum(statusCount('PARSED')), sub: '已生成片段未索引' },
    { label: '已索引', value: formatNum(statusCount('INDEXED')), sub: '可被问答检索' },
    { label: '需处理 / 异常', value: formatNum(statusCount('NEEDS_EXTERNAL_PARSE') + statusCount('REJECTED') + statusCount('FAILED')), sub: `外部 ${statusCount('NEEDS_EXTERNAL_PARSE')} · 拒绝 ${statusCount('REJECTED')} · 失败 ${statusCount('FAILED')}` }
  ])

  const statusLabels: Record<string, string> = {
    PENDING: '待解析', PARSED: '已解析', INDEXED: '已索引', NEEDS_EXTERNAL_PARSE: '待外部解析', REJECTED: '已拒绝', FAILED: '失败'
  }
  const statusLabel = (s: string) => statusLabels[s] || s
  const statusTagType = (s: string) => s === 'INDEXED' ? 'success' : s === 'PARSED' ? '' : s === 'PENDING' ? 'info' : s === 'NEEDS_EXTERNAL_PARSE' ? 'warning' : 'danger'
  const taskLabels: Record<string, string> = { PENDING: '待处理', RUNNING: '执行中', RETRY_WAIT: '等待重试', SUCCEEDED: '成功', FAILED: '失败', REJECTED: '拒绝' }
  const taskLabel = (s: string) => taskLabels[s] || s
  const taskTagType = (s: string) => s === 'SUCCEEDED' ? 'success' : s === 'RUNNING' ? '' : s === 'FAILED' || s === 'REJECTED' ? 'danger' : 'info'

  function formatNum(v: any) { return Number(v || 0).toLocaleString('zh-CN') }
  function formatBytes(v: any) {
    const n = Number(v || 0)
    if (n < 1024) return `${n} B`
    if (n < 1024 * 1024) return `${(n / 1024).toFixed(1)} KB`
    if (n < 1024 * 1024 * 1024) return `${(n / 1024 / 1024).toFixed(2)} MB`
    return `${(n / 1024 / 1024 / 1024).toFixed(2)} GB`
  }
  function formatTime(v: any) {
    if (!v) return '—'
    const d = new Date(v)
    return Number.isNaN(d.getTime()) ? String(v) : d.toLocaleString('zh-CN')
  }
  function fileName(url: string) {
    try { return decodeURIComponent(String(url).split('?')[0].split('/').pop() || url) } catch { return url }
  }
  function shortType(t: string) {
    if (!t) return '—'
    if (t.includes('pdf')) return 'PDF'
    if (t.includes('word') || t.includes('msword')) return 'Word'
    if (t.includes('excel') || t.includes('sheet')) return 'Excel'
    if (t.startsWith('image/')) return '图片'
    return t.length > 14 ? t.slice(0, 12) + '…' : t
  }
  const siteName = (sourceId: string) => {
    const found = sites.value.find((s) => s.sourceId === sourceId || s.siteCode === sourceId)
    return found ? found.name : (sourceId || '—')
  }

  const loadSummarySafe = async () => {
    try {
      summary.value = await fetchAdminAttachmentSummary(filters.site ? { site: filters.site } : {})
    } catch (e: any) { ElMessage.error(e?.message || '加载附件概览失败') }
  }
  const loadList = async () => {
    loading.value = true
    try {
      const data = await fetchAdminAttachments({
        site: filters.site || undefined,
        status: filters.status || undefined,
        q: filters.q || undefined,
        limit: pageSize,
        offset: (page.value - 1) * pageSize
      })
      items.value = data?.items || []
      total.value = Number(data?.total || 0)
    } catch (e: any) { ElMessage.error(e?.message || '加载附件列表失败') } finally { loading.value = false }
  }
  const loadSites = async () => {
    try { const d = await fetchAdminSources(); sites.value = Array.isArray(d) ? d : [] } catch { sites.value = [] }
  }
  const loadAll = async () => { await Promise.all([loadSites(), loadSummarySafe(), loadList()]) }
  const search = async () => { page.value = 1; await Promise.all([loadSummarySafe(), loadList()]) }
  const handleReset = async () => { page.value = 1; await Promise.all([loadSummarySafe(), loadList()]) }

  onMounted(loadAll)
</script>
