<template>
  <div class="policy-dashboard">
    <div v-if="loading && !data" class="art-card p-8 text-center text-g-600">正在加载概览数据…</div>
    <div v-else-if="error && !data" class="art-card p-8 text-center">
      <p class="text-danger mb-4">{{ error }}</p>
      <ElButton type="primary" @click="load">重试</ElButton>
    </div>

    <template v-else-if="data">
      <!-- 顶部统计卡 -->
      <ElRow :gutter="20" class="flex">
        <ElCol v-for="card in statCards" :key="card.label" :xs="24" :sm="12" :lg="6">
          <div class="art-card relative flex flex-col justify-center h-35 px-5 mb-5 max-sm:mb-4">
            <span class="text-g-700 text-sm">{{ card.label }}</span>
            <div class="text-[26px] font-medium mt-2 text-g-900">{{ card.value }}</div>
            <div class="text-xs text-g-600 mt-1">{{ card.sub }}</div>
            <div class="absolute top-0 bottom-0 right-5 m-auto size-12.5 rounded-xl flex-cc bg-theme/10">
              <ArtSvgIcon :icon="card.icon" class="text-xl text-theme" />
            </div>
          </div>
        </ElCol>
      </ElRow>

      <ElRow :gutter="20">
        <!-- 库容量明细 -->
        <ElCol :xs="24" :lg="15">
          <div class="art-card p-5 mb-5">
            <div class="flex items-center justify-between mb-1">
              <div>
                <h3 class="text-base font-semibold text-g-900">知识库容量</h3>
                <p class="text-xs text-g-600 mt-1">
                  已用 {{ formatBytes(totalBytes) }}（PostgreSQL {{ formatBytes(pgBytes) }} · MinIO {{ formatBytes(minioBytes) }}）
                </p>
              </div>
              <ElButton size="small" :loading="loading" @click="load">刷新</ElButton>
            </div>

            <!-- 占比条 -->
            <div class="capacity-bar mt-4" role="img" aria-label="PostgreSQL 与 MinIO 占用占比">
              <div class="capacity-seg pg" :style="{ width: pct(pgBytes, totalBytes) }"></div>
              <div class="capacity-seg minio" :style="{ width: pct(minioBytes, totalBytes) }"></div>
            </div>
            <div class="flex flex-wrap gap-5 text-xs text-g-600 mt-2">
              <span><i class="legend-dot pg"></i>PostgreSQL 数据库 {{ formatBytes(pgBytes) }}</span>
              <span><i class="legend-dot minio"></i>MinIO 对象 {{ formatBytes(minioBytes) }}（{{ minio.objectCount || 0 }} 个对象）</span>
            </div>

            <ElRow :gutter="24" class="mt-5">
              <ElCol :xs="24" :md="12">
                <h4 class="cap-sub-title">PostgreSQL 表占用</h4>
                <p class="cap-total">数据库总计 {{ formatBytes(pg.databaseBytes || 0) }}</p>
                <div v-for="table in pg.tables || []" :key="table.name" class="cap-row">
                  <div class="cap-row-head">
                    <span class="cap-name" :title="table.name">{{ table.name }}</span>
                    <span class="cap-value">{{ formatBytes(table.totalBytes) }}</span>
                  </div>
                  <div class="cap-track">
                    <div class="cap-fill" :style="{ width: pct(table.totalBytes, pg.databaseBytes || 1) }"></div>
                  </div>
                </div>
                <p v-if="!(pg.tables || []).length" class="text-xs text-g-600 mt-2">暂无表占用数据</p>
              </ElCol>
              <ElCol :xs="24" :md="12">
                <h4 class="cap-sub-title">MinIO 对象分布</h4>
                <p class="cap-total">共 {{ minio.objectCount || 0 }} 个对象 · {{ formatBytes(minioBytes) }}</p>
                <div v-for="item in minio.prefixes || []" :key="item.prefix" class="cap-row">
                  <div class="cap-row-head">
                    <span class="cap-name">{{ prefixLabel(item.prefix) }}</span>
                    <span class="cap-value">{{ item.count }} 个 · {{ formatBytes(item.bytes) }}</span>
                  </div>
                  <div class="cap-track">
                    <div class="cap-fill green" :style="{ width: pct(item.bytes, minioBytes || 1) }"></div>
                  </div>
                </div>
                <p v-if="!(minio.prefixes || []).length" class="text-xs text-g-600 mt-2">暂无对象数据</p>
              </ElCol>
            </ElRow>
          </div>

          <!-- 附件解析状态 -->
          <div class="art-card p-5 mb-5">
            <h3 class="text-base font-semibold text-g-900 mb-3">附件解析状态</h3>
            <div class="flex flex-wrap gap-3">
              <div v-for="item in attachmentItems" :key="item.status" class="attach-chip">
                <span class="attach-label">{{ item.label }}</span>
                <strong>{{ item.count }}</strong>
              </div>
              <div v-if="!attachmentItems.length" class="text-xs text-g-600">暂无附件记录</div>
            </div>
          </div>
        </ElCol>

        <!-- 右侧：运行表现与基础计数 -->
        <ElCol :xs="24" :lg="9">
          <div class="art-card p-5 mb-5">
            <h3 class="text-base font-semibold text-g-900 mb-3">AI 运行表现</h3>
            <div class="kv-row"><span>累计运行</span><strong>{{ formatNum(runs.total) }}</strong></div>
            <div class="kv-row"><span>成功率</span><strong>{{ runs.successRate == null ? '—' : runs.successRate + '%' }}</strong></div>
            <div class="kv-row"><span>平均耗时</span><strong>{{ formatDuration(runs.avgDurationMs) }}</strong></div>
            <div class="kv-row"><span>被拒绝请求</span><strong>{{ formatNum(runs.rejected) }}</strong></div>
          </div>

          <div class="art-card p-5 mb-5">
            <h3 class="text-base font-semibold text-g-900 mb-3">账号与对话</h3>
            <div class="kv-row"><span>注册用户</span><strong>{{ formatNum(stats.users) }}</strong></div>
            <div class="kv-row"><span>会话数</span><strong>{{ formatNum(stats.conversations) }}</strong></div>
            <div class="kv-row"><span>消息数</span><strong>{{ formatNum(stats.messages) }}</strong></div>
            <div class="kv-row"><span>收藏集</span><strong>{{ formatNum(stats.favoriteCollections) }}</strong></div>
            <div class="kv-row"><span>用户反馈</span><strong>{{ formatNum(feedback.total) }}（好评率 {{ feedback.positiveRate == null ? '—' : feedback.positiveRate + '%' }}）</strong></div>
          </div>

          <div class="art-card p-5 mb-5">
            <h3 class="text-base font-semibold text-g-900 mb-3">知识库计数</h3>
            <div class="kv-row"><span>已登记文档</span><strong>{{ formatNum(counts.documents) }}</strong></div>
            <div class="kv-row"><span>已发布索引</span><strong>{{ formatNum(counts.indexedDocuments) }}</strong></div>
            <div class="kv-row"><span>内容版本</span><strong>{{ formatNum(counts.versions) }}</strong></div>
            <div class="kv-row"><span>知识片段</span><strong>{{ formatNum(counts.chunks) }}</strong></div>
            <div class="kv-row"><span>向量（片段）</span><strong>{{ formatNum(counts.embeddings) }}</strong></div>
            <div class="kv-row"><span>来源抓取记录</span><strong>{{ formatNum(counts.captures) }}</strong></div>
            <p v-if="capacity.collectedAt" class="text-xs text-g-600 mt-2">统计时间：{{ formatTime(capacity.collectedAt) }}</p>
          </div>
        </ElCol>
      </ElRow>
    </template>
  </div>
</template>

<script setup lang="ts">
  import { fetchAdminCapacity, fetchAdminDashboard } from '@/api/policy'

  defineOptions({ name: 'PolicyOverview' })

  const data = ref<any>(null)
  const capacity = ref<any>({})
  const loading = ref(false)
  const error = ref('')

  const stats = computed(() => data.value?.stats || {})
  const runs = computed(() => data.value?.runs || {})
  const feedback = computed(() => data.value?.feedback || {})
  const counts = computed(() => capacity.value?.counts || {})
  const pg = computed(() => capacity.value?.postgres || {})
  const minio = computed(() => capacity.value?.minio || {})
  const pgBytes = computed(() => Number(pg.value.databaseBytes || 0))
  const minioBytes = computed(() => Number(minio.value.totalBytes || 0))
  const totalBytes = computed(() => pgBytes.value + minioBytes.value)

  const statCards = computed(() => [
    {
      label: '已发布文档',
      value: formatNum(counts.value.indexedDocuments),
      sub: `已登记文档 ${formatNum(counts.value.documents)} 篇`,
      icon: 'ri:file-list-3-line'
    },
    {
      label: '知识片段',
      value: formatNum(counts.value.chunks),
      sub: `向量 ${formatNum(counts.value.embeddings)} 条`,
      icon: 'ri:stack-line'
    },
    {
      label: '库容量',
      value: formatBytes(totalBytes.value),
      sub: `PG ${formatBytes(pgBytes.value)} · MinIO ${formatBytes(minioBytes.value)}`,
      icon: 'ri:hard-drive-3-line'
    },
    {
      label: '来源抓取记录',
      value: formatNum(counts.value.captures),
      sub: `附件 ${formatNum(counts.value.attachments)} 个`,
      icon: 'ri:global-line'
    }
  ])

  const ATTACH_LABELS: Record<string, string> = {
    PENDING: '待解析',
    PARSED: '已解析',
    INDEXED: '已索引',
    NEEDS_EXTERNAL_PARSE: '待外部解析',
    REJECTED: '已拒绝',
    FAILED: '失败'
  }
  const attachmentItems = computed(() =>
    Object.entries(counts.value.attachmentStatus || {}).map(([status, count]) => ({
      status,
      label: ATTACH_LABELS[status] || status,
      count
    }))
  )

  const PREFIX_LABELS: Record<string, string> = {
    raw: '原始原件（页面与附件）',
    parsed: '附件解析文本',
    normalized: '规范化正文（旧版）',
    capture: '抓取清单（旧版）',
    batches: '早期批次清单',
    updates: '更新报告',
    other: '其他对象'
  }
  function prefixLabel(value: any) {
    return PREFIX_LABELS[String(value || '')] || '其他对象'
  }

  function formatNum(value: any) {
    const n = Number(value || 0)
    return Number.isFinite(n) ? n.toLocaleString('zh-CN') : '0'
  }

  function formatBytes(value: any) {
    let n = Number(value || 0)
    if (!Number.isFinite(n) || n <= 0) return '0 B'
    const units = ['B', 'KB', 'MB', 'GB', 'TB']
    let i = 0
    while (n >= 1024 && i < units.length - 1) {
      n /= 1024
      i++
    }
    return `${n >= 100 || i === 0 ? Math.round(n) : n.toFixed(1)} ${units[i]}`
  }

  function pct(part: any, total: any) {
    const t = Number(total || 0)
    if (t <= 0) return '0%'
    return `${Math.min(100, (Number(part || 0) / t) * 100).toFixed(1)}%`
  }

  function formatDuration(ms: any) {
    const n = Number(ms || 0)
    if (!Number.isFinite(n) || n <= 0) return '—'
    if (n < 1000) return `${Math.round(n)} ms`
    if (n < 60000) return `${(n / 1000).toFixed(1)} s`
    return `${(n / 60000).toFixed(1)} min`
  }

  function formatTime(value: any) {
    if (!value) return ''
    const d = new Date(value)
    return Number.isNaN(d.getTime()) ? String(value) : d.toLocaleString('zh-CN')
  }

  const load = async () => {
    loading.value = true
    error.value = ''
    try {
      const [dashboard, cap] = await Promise.all([
        fetchAdminDashboard(7),
        fetchAdminCapacity()
      ])
      data.value = dashboard
      capacity.value = cap || {}
    } catch (e: any) {
      error.value = e?.message || '加载概览失败'
    } finally {
      loading.value = false
    }
  }

  onMounted(load)
</script>

<style scoped lang="scss">
  .capacity-bar {
    display: flex;
    height: 10px;
    border-radius: 999px;
    overflow: hidden;
    background: var(--art-gray-200, #eef0f4);
  }
  .capacity-seg.pg {
    background: #3b82f6;
  }
  .capacity-seg.minio {
    background: #22c55e;
  }
  .legend-dot {
    display: inline-block;
    width: 8px;
    height: 8px;
    border-radius: 50%;
    margin-right: 4px;
  }
  .legend-dot.pg {
    background: #3b82f6;
  }
  .legend-dot.minio {
    background: #22c55e;
  }
  .cap-sub-title {
    font-size: 14px;
    font-weight: 600;
    color: var(--art-gray-900, #1f2937);
    margin-bottom: 4px;
  }
  .cap-total {
    font-size: 12px;
    color: var(--art-gray-600, #6b7280);
    margin-bottom: 12px;
  }
  .cap-row {
    margin-bottom: 10px;
  }
  .cap-row-head {
    display: flex;
    justify-content: space-between;
    gap: 8px;
    font-size: 12px;
    margin-bottom: 4px;
  }
  .cap-name {
    color: var(--art-gray-700, #4b5563);
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
  .cap-value {
    color: var(--art-gray-600, #6b7280);
    flex-shrink: 0;
  }
  .cap-track {
    height: 6px;
    border-radius: 999px;
    background: var(--art-gray-200, #eef0f4);
    overflow: hidden;
  }
  .cap-fill {
    height: 100%;
    border-radius: 999px;
    background: #3b82f6;
    min-width: 2px;
  }
  .cap-fill.green {
    background: #22c55e;
  }
  .attach-chip {
    display: inline-flex;
    align-items: center;
    gap: 8px;
    padding: 6px 12px;
    border-radius: 999px;
    background: var(--art-gray-100, #f5f6f8);
    font-size: 12px;
  }
  .attach-label {
    color: var(--art-gray-600, #6b7280);
  }
  .kv-row {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 12px;
    padding: 7px 0;
    font-size: 13px;
    border-bottom: 1px dashed var(--art-gray-200, #eef0f4);
  }
  .kv-row:last-of-type {
    border-bottom: 0;
  }
  .kv-row span {
    color: var(--art-gray-600, #6b7280);
  }
  .kv-row strong {
    color: var(--art-gray-900, #1f2937);
    font-weight: 600;
  }
</style>
