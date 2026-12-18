<template>
  <div class="policy-storage">
    <ElRow :gutter="20" class="flex">
      <ElCol v-for="card in cards" :key="card.label" :xs="12" :lg="6">
        <div class="art-card flex flex-col justify-center h-32 px-5 mb-5 max-sm:mb-4">
          <span class="text-g-700 text-sm">{{ card.label }}</span>
          <div class="text-[24px] font-medium mt-1.5 text-g-900">{{ card.value }}</div>
          <div class="text-xs text-g-600 mt-1">{{ card.sub }}</div>
        </div>
      </ElCol>
    </ElRow>

    <div class="art-card p-5 mb-5">
      <div class="flex flex-wrap items-center justify-between gap-3 mb-3">
        <div>
          <h3 class="text-base font-semibold text-g-900 m-0">对象分类分布</h3>
          <p class="text-xs text-g-600 mt-1 mb-0">原始原件长期保留；附件解析文本为可再生产物；点击分类可筛选对象列表</p>
        </div>
        <ElButton :loading="loading" @click="loadAll">刷新</ElButton>
      </div>
      <div class="prefix-grid">
        <button type="button" class="prefix-card" :class="{ active: prefix === '' }" @click="selectPrefix('')">
          <span class="prefix-name">全部对象</span>
          <span class="prefix-meta">{{ formatNum(summary?.objectCount) }} 个 · {{ formatBytes(summary?.totalBytes) }}</span>
        </button>
        <button v-for="item in summary?.prefixes || []" :key="item.prefix" type="button" class="prefix-card" :class="{ active: prefix === item.prefix }" @click="selectPrefix(item.prefix)">
          <span class="prefix-name">{{ prefixLabel(item.prefix) }}</span>
          <span class="prefix-meta">{{ formatNum(item.count) }} 个 · {{ formatBytes(item.bytes) }}</span>
          <span class="prefix-track"><span class="prefix-fill" :style="{ width: pct(item.bytes) + '%' }"></span></span>
        </button>
      </div>
      <div class="flex flex-wrap gap-4 mt-4 text-xs text-g-600">
        <span>Bucket：{{ summary?.bucket || '—' }} / {{ summary?.corpusPrefix || '—' }}</span>
        <span>API：{{ summary?.endpoint || '—' }}</span>
        <a v-if="summary?.consoleUrl" class="text-theme" :href="summary.consoleUrl" target="_blank" rel="noopener noreferrer">打开控制台 ↗</a>
        <span>状态：{{ summary?.available === false ? '不可用' : '可用' }}</span>
      </div>
    </div>

    <div class="art-card p-5">
      <div class="flex items-center justify-between gap-3 mb-2">
        <h3 class="text-base font-semibold text-g-900 m-0">对象列表</h3>
        <span class="text-xs text-g-600">当前分类：{{ prefix ? prefixLabel(prefix) : '全部对象' }}</span>
      </div>
      <ArtSearchBar v-model="filters" :items="searchItems" :show-expand="false" @search="search" @reset="reset" />
      <ElTable :data="items" v-loading="loading" stripe style="width: 100%">
        <ElTableColumn label="分类" width="170">
          <template #default="{ row }">{{ prefixLabel(String(row.key || '').split('/')[0]) }}</template>
        </ElTableColumn>
        <ElTableColumn label="对象路径" min-width="300" show-overflow-tooltip>
          <template #default="{ row }"><code class="text-xs">{{ row.key }}</code></template>
        </ElTableColumn>
        <ElTableColumn label="大小" width="110">
          <template #default="{ row }">{{ formatBytes(row.size) }}</template>
        </ElTableColumn>
        <ElTableColumn label="操作" width="120" fixed="right">
          <template #default="{ row }">
            <a class="text-theme mr-3" :href="'/api' + row.downloadUrl" target="_blank" rel="noopener noreferrer">查看</a>
            <a class="text-theme" :href="'/api' + row.downloadUrl + '&download=true'">下载</a>
          </template>
        </ElTableColumn>
      </ElTable>
      <div class="flex justify-end mt-4">
        <ElPagination v-model:current-page="page" :page-size="pageSize" :total="total" layout="total, prev, pager, next" background @current-change="loadList" />
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
  import { ElMessage } from 'element-plus'
  import ArtSearchBar from '@/components/core/forms/art-search-bar/index.vue'
  import { fetchAdminStorageObjects, fetchAdminStorageSummary } from '@/api/policy'

  defineOptions({ name: 'PolicyStorage' })

  const PREFIX_LABELS: Record<string, string> = {
    raw: '原始原件（页面与附件）',
    parsed: '附件解析文本',
    normalized: '规范化正文（旧版）',
    capture: '抓取清单（旧版）',
    batches: '早期批次清单',
    updates: '更新报告',
    other: '其他对象'
  }
  const prefixLabel = (p: string) => PREFIX_LABELS[p] || '其他对象'
  const pageSize = 20
  const page = ref(1)
  const total = ref(0)
  const items = ref<any[]>([])
  const summary = ref<any>({})
  const loading = ref(false)
  const prefix = ref('')
  const filters = reactive<Record<string, any>>({ q: '' })
  const searchItems = [
    { label: '关键词', key: 'q', type: 'input', props: { placeholder: '搜索对象路径（支持路径片段）', clearable: true } }
  ]

  const cards = computed(() => [
    { label: '对象总数', value: formatNum(summary.value?.objectCount), sub: `分类 ${(summary.value?.prefixes || []).length} 个` },
    { label: '总占用空间', value: formatBytes(summary.value?.totalBytes), sub: `${summary.value?.bucket || '—'} / ${summary.value?.corpusPrefix || '—'}` },
    { label: 'MinIO 状态', value: summary.value?.available === false ? '不可用' : '可用', sub: summary.value?.endpoint || '—' },
    { label: '存储水位', value: formatBytes(Number(summary.value?.totalBytes || 0)), sub: '原始原件 + 可再生产物' }
  ])

  const formatNum = (v: any) => Number(v || 0).toLocaleString('zh-CN')
  function formatBytes(v: any) {
    const n = Number(v || 0)
    if (n < 1024) return `${n} B`
    if (n < 1024 * 1024) return `${(n / 1024).toFixed(1)} KB`
    if (n < 1024 * 1024 * 1024) return `${(n / 1024 / 1024).toFixed(2)} MB`
    return `${(n / 1024 / 1024 / 1024).toFixed(2)} GB`
  }
  const pct = (bytes: any) => {
    const t = Number(summary.value?.totalBytes || 0)
    return t > 0 ? Math.min(100, (Number(bytes || 0) / t) * 100) : 0
  }

  const loadSummary = async () => {
    try { summary.value = await fetchAdminStorageSummary() } catch (e: any) { ElMessage.error(e?.message || '加载对象存储概览失败') }
  }
  const loadList = async () => {
    loading.value = true
    try {
      const data = await fetchAdminStorageObjects({ prefix: prefix.value || undefined, q: filters.q || undefined, limit: pageSize, offset: (page.value - 1) * pageSize })
      items.value = data?.items || []
      total.value = Number(data?.total || 0)
    } catch (e: any) { ElMessage.error(e?.message || '加载对象列表失败') } finally { loading.value = false }
  }
  const loadAll = async () => { await Promise.all([loadSummary(), loadList()]) }
  const search = () => { page.value = 1; loadList() }
  const reset = () => { prefix.value = ''; page.value = 1; loadList() }
  const selectPrefix = (v: any) => { prefix.value = v; search() }
  onMounted(loadAll)
</script>

<style scoped lang="scss">
  .prefix-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(210px, 1fr)); gap: 10px; }
  .prefix-card { text-align: left; border: 1px solid var(--art-gray-200, #e5e9f1); border-radius: 10px; padding: 10px 12px; background: var(--art-box-color, #fff); cursor: pointer; display: flex; flex-direction: column; gap: 4px; }
  .prefix-card:hover { border-color: #93b4f5; }
  .prefix-card.active { border-color: #2563eb; background: rgba(37, 99, 235, 0.06); }
  .prefix-name { font-size: 13px; font-weight: 600; color: var(--art-gray-900, #1e293b); }
  .prefix-meta { font-size: 12px; color: var(--art-gray-600, #64748b); }
  .prefix-track { height: 5px; border-radius: 999px; background: var(--art-gray-100, #eef2f7); overflow: hidden; margin-top: 2px; }
  .prefix-fill { display: block; height: 100%; border-radius: 999px; background: #22c55e; min-width: 2px; }
</style>
