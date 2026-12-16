<template>
  <div>
    <div class="ad-page-head">
      <div>
        <h1>抓取批次详情</h1>
        <p v-if="batch">{{ batch.siteName }}</p>
      </div>
      <div class="ad-page-actions">
        <RouterLink :to="{ name: 'AdminSourceSite', params: { siteCode: route.params.siteCode }, query: route.query }" class="ad-btn">
          返回站点详情
        </RouterLink>
      </div>
    </div>

    <div v-if="loading" class="ad-list-panel ad-list-message" role="status">正在加载批次详情…</div>
    <div v-else-if="error" class="ad-list-panel ad-list-message" role="alert">
      <p>{{ error }}</p>
      <button type="button" class="ad-btn" @click="load">重试</button>
    </div>
    <template v-else-if="batch">
      <section class="ad-list-panel ad-site-overview" aria-labelledby="batch-heading">
        <div class="ad-heading-row">
          <h2 id="batch-heading">{{ batch.batchId }}</h2>
          <span class="ad-status" :data-tone="batchStatus[batch.status]?.tone">
            {{ batchStatus[batch.status]?.label || batch.status }}
          </span>
        </div>
        <dl class="ad-site-facts">
          <div><dt>创建时间</dt><dd>{{ formatAdminTime(batch.createdAt) }}</dd></div>
          <div><dt>开始时间</dt><dd>{{ formatAdminTime(batch.startedAt) }}</dd></div>
          <div><dt>完成时间</dt><dd>{{ formatAdminTime(batch.finishedAt) }}</dd></div>
          <div>
            <dt>对比批次</dt>
            <dd>
              <RouterLink
                v-if="batch.compareRunId"
                :to="{ name: 'AdminSourceBatch', params: { siteCode: route.params.siteCode, batchId: batch.compareRunId }, query: route.query }"
              >{{ batch.compareBatchId }}</RouterLink>
              <span v-else>—</span>
            </dd>
          </div>
        </dl>
        <p v-if="batch.errorMessage" class="ad-error">{{ batch.errorMessage }}</p>
      </section>
      <section class="ad-list-panel" aria-labelledby="summary-heading">
        <div class="ad-list-head">
          <div><h2 id="summary-heading">抓取结果</h2><p>时间均为北京时间。</p></div>
          <button type="button" class="ad-btn" @click="load">刷新</button>
        </div>
        <div class="ad-table-wrap">
          <table class="ad-table">
            <thead><tr><th scope="col">阶段</th><th scope="col">统计</th></tr></thead>
            <tbody>
              <tr v-for="group in groups" :key="group.label">
                <th scope="row">{{ group.label }}</th>
                <td>
                  <dl class="ad-batch-metrics">
                    <div v-for="item in group.items" :key="item.label">
                      <dt>{{ item.label }}</dt><dd>{{ formatCount(item.value) }}</dd>
                    </div>
                  </dl>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </section>
    </template>
  </div>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { getAdminSourceBatch } from '../../api'
import { batchStatus, formatAdminTime, formatCount } from './admin-format'

const route = useRoute()
const loading = ref(true)
const error = ref('')
const batch = ref(null)
let requestId = 0

const metrics = [
  { label: '抓取入口', key: 'root', fields: { total: '入口数' } },
  { label: '列表发现', key: 'index', fields: { total: '发现', processed: '已处理', failed: '失败', ignored: '跳过' } },
  { label: '政策详情', key: 'guide', fields: { total: '记录数', new: '新增', changed: '变更', unchanged: '未变' } },
  { label: '附件下载', key: 'attachment', fields: { total: '记录数', success: '下载成功', failed: '下载失败' } }
]
const groups = computed(() => metrics.map(({ label, key, fields }) => ({
  label,
  items: Object.entries(fields).map(([field, title]) => ({ label: title, value: batch.value?.stats?.[key]?.[field] }))
})))

async function load() {
  const current = ++requestId
  loading.value = true
  error.value = ''
  try {
    const result = await getAdminSourceBatch(route.params.siteCode, route.params.batchId)
    if (current === requestId) batch.value = result
  } catch (err) {
    if (current === requestId) error.value = err?.response?.data?.message || '抓取批次加载失败'
  } finally {
    if (current === requestId) loading.value = false
  }
}

watch(() => [route.params.siteCode, route.params.batchId], load, { immediate: true })
</script>
