<template>
  <div class="policy-knowledge">
    <!-- 页头紧凑统计 -->
    <div class="art-card p-5 mb-5">
      <div class="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h2 class="text-xl font-semibold text-g-900 m-0">知识库</h2>
          <p class="text-sm text-g-600 mt-2 mb-0">
            已发布 <strong class="text-g-900">{{ formatNum(counts.indexedDocuments) }}</strong> 篇
            <span class="mx-2 text-g-300">·</span> 片段 <strong class="text-g-900">{{ formatNum(counts.chunks) }}</strong>
            <span class="mx-2 text-g-300">·</span> 向量 <strong class="text-g-900">{{ formatNum(counts.embeddings) }}</strong>
            <span class="mx-2 text-g-300">·</span> 占用 <strong class="text-g-900">{{ formatBytes(totalBytes) }}</strong>
          </p>
        </div>
        <ElButton :loading="loading" @click="load">刷新</ElButton>
      </div>
    </div>

    <div class="art-card p-5">
      <h3 class="text-base font-semibold text-g-900 mb-2 mt-0">已发布文档（{{ formatNum(filteredDocs.length) }} / {{ formatNum(documents.length) }}）</h3>
      <ArtSearchBar v-model="filters" :items="searchItems" :show-expand="false" @search="onSearch" @reset="onSearch" />

      <ElTable :data="pagedDocs" v-loading="loading" stripe style="width: 100%">
        <ElTableColumn prop="title" label="政策标题" min-width="320" show-overflow-tooltip />
        <ElTableColumn prop="sourceId" label="来源" min-width="160" show-overflow-tooltip />
        <ElTableColumn label="片段数" width="90" align="right">
          <template #default="{ row }">{{ formatNum(row.chunks) }}</template>
        </ElTableColumn>
        <ElTableColumn label="发布日期" min-width="150">
          <template #default="{ row }">{{ row.publishedAt || '—' }}</template>
        </ElTableColumn>
        <ElTableColumn label="批次" min-width="160" show-overflow-tooltip>
          <template #default="{ row }">{{ row.batchId || '—' }}</template>
        </ElTableColumn>
        <ElTableColumn label="操作" width="100" fixed="right">
          <template #default="{ row }">
            <ElButton link type="primary" @click="openChunks(row)">查看片段</ElButton>
          </template>
        </ElTableColumn>
      </ElTable>
      <div class="flex justify-end mt-4">
        <ElPagination
          v-model:current-page="page"
          :page-size="pageSize"
          :total="filteredDocs.length"
          layout="total, prev, pager, next"
          background
        />
      </div>
    </div>

    <ElDialog v-model="chunkDialog" :title="chunkDoc?.title || '文档片段'" width="min(860px, 94vw)" append-to-body>
      <div v-loading="chunkLoading" class="chunk-list">
        <div v-for="chunk in chunks" :key="chunk.id" class="chunk-item">
          <div class="chunk-head">
            <span class="chunk-index">#{{ chunk.ordinal + 1 }}</span>
            <span class="chunk-kind">{{ kindLabel(chunk.kind) }}</span>
          </div>
          <p class="chunk-text">{{ chunk.text }}</p>
        </div>
        <p v-if="!chunkLoading && !chunks.length" class="text-xs text-g-600 text-center py-6">暂无片段</p>
      </div>
    </ElDialog>
  </div>
</template>

<script setup lang="ts">
  import { ElMessage } from 'element-plus'
  import ArtSearchBar from '@/components/core/forms/art-search-bar/index.vue'
  import { fetchAdminCapacity, fetchAdminDocumentChunks, fetchAdminDocuments } from '@/api/policy'

  defineOptions({ name: 'PolicyKnowledge' })

  const capacity = ref<any>({})
  const documents = ref<any[]>([])
  const loading = ref(false)
  const filters = reactive<Record<string, any>>({ q: '' })
  const searchItems = [
    { label: '关键词', key: 'q', type: 'input', props: { placeholder: '搜索标题或来源标识', clearable: true } }
  ]
  const page = ref(1)
  const pageSize = 15
  const chunkDialog = ref(false)
  const chunkLoading = ref(false)
  const chunkDoc = ref<any>(null)
  const chunks = ref<any[]>([])

  const counts = computed(() => capacity.value?.counts || {})
  const totalBytes = computed(
    () =>
      Number(capacity.value?.postgres?.databaseBytes || 0) +
      Number(capacity.value?.minio?.totalBytes || 0)
  )

  const filteredDocs = computed(() => {
    const kw = String(filters.q || '').trim().toLowerCase()
    if (!kw) return documents.value
    return documents.value.filter(
      (d) =>
        String(d.title || '').toLowerCase().includes(kw) ||
        String(d.sourceId || '').toLowerCase().includes(kw)
    )
  })
  const pagedDocs = computed(() => {
    const start = (page.value - 1) * pageSize
    return filteredDocs.value.slice(start, start + pageSize)
  })

  const onSearch = () => {
    page.value = 1
  }

  const formatNum = (v: any) => Number(v || 0).toLocaleString('zh-CN')
  const formatBytes = (v: any) => {
    let n = Number(v || 0)
    if (!Number.isFinite(n) || n <= 0) return '0 B'
    const units = ['B', 'KB', 'MB', 'GB', 'TB']
    let i = 0
    while (n >= 1024 && i < units.length - 1) {
      n /= 1024
      i++
    }
    return `${n >= 100 || i === 0 ? Math.round(n) : n.toFixed(1)} ${units[i]}`
  }
  const kindLabel = (kind?: string) =>
    ({ HEADING: '标题', PARAGRAPH: '段落', TABLE: '表格' } as any)[kind || ''] || kind || '段落'

  const load = async () => {
    loading.value = true
    try {
      const [cap, docs] = await Promise.all([fetchAdminCapacity(), fetchAdminDocuments()])
      capacity.value = cap || {}
      documents.value = docs?.documents || []
    } catch (e: any) {
      ElMessage.error(e?.message || '加载知识库失败')
    } finally {
      loading.value = false
    }
  }

  const openChunks = async (row: any) => {
    chunkDoc.value = row
    chunks.value = []
    chunkDialog.value = true
    chunkLoading.value = true
    try {
      const data = await fetchAdminDocumentChunks(row.versionId)
      chunks.value = data?.chunks || []
    } catch (e: any) {
      ElMessage.error(e?.message || '读取片段失败')
    } finally {
      chunkLoading.value = false
    }
  }

  onMounted(load)
</script>

<style scoped lang="scss">
  .chunk-list {
    max-height: 60vh;
    overflow-y: auto;
  }
  .chunk-item {
    padding: 10px 12px;
    margin-bottom: 8px;
    border-radius: 8px;
    background: var(--art-gray-50, #f8fafc);
    border: 1px solid var(--art-gray-200, #eef0f4);
  }
  .chunk-head {
    display: flex;
    align-items: center;
    gap: 8px;
    margin-bottom: 4px;
    font-size: 12px;
  }
  .chunk-index {
    color: #2563eb;
    font-weight: 600;
  }
  .chunk-kind {
    padding: 0 8px;
    border-radius: 999px;
    background: var(--art-gray-100, #eef0f4);
    color: var(--art-gray-600, #6b7280);
  }
  .chunk-text {
    margin: 0;
    font-size: 13px;
    line-height: 1.8;
    color: var(--art-gray-800, #374151);
    white-space: pre-wrap;
    word-break: break-word;
  }
</style>
