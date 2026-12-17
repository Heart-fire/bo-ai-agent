<template>
  <section class="ad-card ad-dash-summary" aria-labelledby="ad-overview-heading">
    <h1 id="ad-overview-heading">政策数据概览</h1>
    <div class="ad-overview-metrics">
      <section class="ad-overview-metric">
        <span class="ad-stat-icon purple"><AdminIcon name="snapshot" /></span>
        <div class="ad-stat-body">
          <h2>入库快照</h2>
          <RouterLink class="ad-summary-number" to="/admin/resources/snapshots">{{ formatCount(stats.captures) }}</RouterLink>
          <p>已登记采集记录</p>
        </div>
      </section>

      <section class="ad-overview-metric">
        <span class="ad-stat-icon"><AdminIcon name="knowledge" /></span>
        <div class="ad-stat-body">
          <h2>知识库文档</h2>
          <strong class="ad-summary-number">{{ formatCount(stats.documents) }}</strong>
          <p>已登记文档</p>
        </div>
      </section>

      <section class="ad-overview-metric">
        <span class="ad-stat-icon green"><AdminIcon name="knowledge" /></span>
        <div class="ad-stat-body">
          <h2>已发布索引</h2>
          <RouterLink class="ad-summary-number" to="/admin/knowledge">{{ formatCount(stats.indexedDocuments) }}</RouterLink>
          <p>可用于问答检索</p>
        </div>
      </section>

      <section class="ad-overview-metric">
        <span class="ad-stat-icon purple"><AdminIcon name="users" /></span>
        <div class="ad-stat-body">
          <h2>注册用户</h2>
          <RouterLink class="ad-summary-number" to="/admin/users" aria-label="查看注册用户列表">
            {{ formatCount(stats.users) }}
          </RouterLink>
        </div>
      </section>

      <section class="ad-overview-metric ad-overview-activity">
        <span class="ad-stat-icon"><AdminIcon name="collect" /></span>
        <div class="ad-stat-body">
          <h2>最近抓取</h2>
          <RouterLink :to="captureLink" class="ad-summary-value">{{ captureTitle }}</RouterLink>
          <p v-if="latestBatch">
            <span class="ad-status" :data-tone="batchStatus[latestBatch.status]?.tone">
              {{ batchStatus[latestBatch.status]?.label || latestBatch.status }}
            </span>
            <span> · 成功 {{ formatCount(latestBatch.successCount) }} / 发现 {{ formatCount(latestBatch.indexCount) }}</span>
          </p>
          <p v-if="latestBatch">
            {{ capture.site.name }} · {{ formatAdminTime(latestBatch.startedAt || latestBatch.createdAt) }}
          </p>
        </div>
      </section>

      <section class="ad-overview-metric ad-overview-activity">
        <span class="ad-stat-icon amber"><AdminIcon name="updates" /></span>
        <div class="ad-stat-body">
          <h2>最近政策更新</h2>
          <RouterLink class="ad-summary-value" to="/admin/updates">{{ updateTitle }}</RouterLink>
          <template v-if="latestUpdate?.available">
            <p>新增 {{ formatCount(latestUpdate.newCount) }} · 变更 {{ formatCount(latestUpdate.changedCount) }}</p>
            <p>
              <span class="ad-status" :data-tone="updateStatusTone(latestUpdate.status)">
                {{ updateStatusLabel(latestUpdate.status) }}
              </span>
              <span> · 影响 {{ formatCount(latestUpdate.affectedCaseCount) }} 道题</span>
            </p>
          </template>
        </div>
      </section>
    </div>
  </section>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { getAdminPolicyUpdates, getAdminSourceBatches, getAdminSources } from '../../api'
import AdminIcon from './AdminIcon.vue'
import { batchStatus, formatAdminTime, formatCount, updateStatusLabel, updateStatusTone } from './admin-format'

defineProps({ stats: { type: Object, required: true } })

const capture = ref({ loading: true })
const updates = ref({ loading: true })
const latestBatch = computed(() => capture.value.batch)
const latestUpdate = computed(() => updates.value.report)
const captureLink = computed(() => latestBatch.value
  ? { name: 'AdminSourceBatch', params: { siteCode: capture.value.site.siteCode, batchId: latestBatch.value.id } }
  : { name: 'AdminSources' })
const captureTitle = computed(() => {
  if (capture.value.loading) return '正在读取抓取记录…'
  if (capture.value.error) return '暂时无法读取抓取记录'
  return latestBatch.value?.batchId || '暂无抓取批次'
})
const updateTitle = computed(() => {
  if (updates.value.loading) return '正在读取更新记录…'
  if (updates.value.error || latestUpdate.value?.available === false) return '更新报告暂不可读'
  return latestUpdate.value ? latestUpdate.value.batchId || '查看最新更新报告' : '暂无已发布更新报告'
})

async function loadCapture() {
  try {
    const sites = await getAdminSources()
    const candidates = await Promise.all(sites.filter((site) => site.batchCount > 0).map(async (site) => {
      const result = await getAdminSourceBatches(site.siteCode, { limit: 1, offset: 0 })
      return { site, batch: result.items?.[0] }
    }))
    capture.value = candidates
      .filter(({ batch }) => batch)
      .sort((a, b) => Date.parse(b.batch.createdAt) - Date.parse(a.batch.createdAt) || b.batch.id - a.batch.id)[0] || {}
  } catch {
    capture.value = { error: true }
  }
}

async function loadUpdates() {
  try {
    const result = await getAdminPolicyUpdates()
    updates.value = { report: result.updates?.[0], error: Boolean(result.error) }
  } catch {
    updates.value = { error: true }
  }
}

onMounted(() => {
  loadCapture()
  loadUpdates()
})
</script>
