<template>
  <div>
    <div class="ad-page-head">
      <div>
        <h1>{{ site?.name || '站点详情' }}</h1>
      </div>
      <div class="ad-page-actions">
        <RouterLink :to="{ name: 'AdminSources', query: listQuery }" class="ad-btn">返回网站列表</RouterLink>
      </div>
    </div>

    <div v-if="!site && loading" class="ad-list-panel ad-list-message" role="status">正在加载站点…</div>

    <template v-if="site">
      <section class="ad-list-panel ad-site-overview" aria-labelledby="site-heading">
        <h2 id="site-heading">站点信息</h2>
        <dl class="ad-site-facts">
          <div><dt>网站名称</dt><dd>{{ site.name }}</dd></div>
          <div><dt>站点编码</dt><dd>{{ site.siteCode }}</dd></div>
          <div><dt>网站首页</dt><dd><a :href="site.homeUrl" target="_blank" rel="noopener noreferrer">{{ site.homeUrl }} ↗</a></dd></div>
          <div><dt>最近抓取（北京时间）</dt><dd>{{ formatAdminTime(site.lastCrawledAt) }}</dd></div>
        </dl>
      </section>

      <div class="ad-site-stats" aria-label="站点统计">
        <div v-for="stat in stats" :key="stat.label" class="ad-list-panel ad-site-stat">
          <span>{{ stat.label }}</span>
          <strong>{{ formatCount(stat.value) }}</strong>
          <small>{{ stat.detail }}</small>
        </div>
      </div>
    </template>

    <div v-if="error && !site" class="ad-list-panel ad-list-message" role="alert">
      <p>{{ error }}</p>
      <button type="button" class="ad-btn" @click="load">重试</button>
    </div>

    <section v-if="site" class="ad-list-panel" aria-labelledby="batches-heading" :aria-busy="loading">
      <div class="ad-list-head">
        <div>
          <h2 id="batches-heading">抓取批次</h2>
          <p>每条记录对应一次抓取任务，时间均为北京时间。</p>
        </div>
        <button type="button" class="ad-btn" :disabled="loading" @click="load">刷新</button>
      </div>
      <div v-if="loading" class="ad-list-message" role="status">正在加载批次…</div>
      <div v-else-if="error" class="ad-list-message" role="alert">
        <p>{{ error }}</p>
        <button type="button" class="ad-btn" @click="load">重试</button>
      </div>
      <template v-else>
        <div class="ad-table-wrap">
          <table class="ad-table">
            <thead>
              <tr>
                <th scope="col">批次编号</th>
                <th scope="col">状态</th>
                <th scope="col" class="num">发现</th>
                <th scope="col" class="num">成功</th>
                <th scope="col" class="num">失败</th>
                <th scope="col">开始时间</th>
                <th scope="col">完成时间</th>
                <th scope="col" class="actions">操作</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="batch in batches" :key="batch.id">
                <td class="ad-record-title">{{ batch.batchId }}</td>
                <td>
                  <span class="ad-status" :data-tone="batchStatus[batch.status]?.tone">
                    {{ batchStatus[batch.status]?.label || batch.status }}
                  </span>
                </td>
                <td class="num">{{ formatCount(batch.indexCount) }}</td>
                <td class="num">{{ formatCount(batch.successCount) }}</td>
                <td class="num">{{ formatCount(batch.failedCount) }}</td>
                <td class="ad-cell-time">{{ formatAdminTime(batch.startedAt) }}</td>
                <td class="ad-cell-time">{{ formatAdminTime(batch.finishedAt) }}</td>
                <td class="actions">
                  <RouterLink
                    :to="{ name: 'AdminSourceBatch', params: { siteCode: site.siteCode, batchId: batch.id }, query: route.query }"
                    :aria-label="`查看批次 ${batch.batchId}`"
                  >查看</RouterLink>
                </td>
              </tr>
              <tr v-if="!batches.length"><td colspan="8" class="ad-empty">暂无抓取批次</td></tr>
            </tbody>
          </table>
        </div>
        <AdminPagination :total="total" :page="page" :size="size" @change="goToPage" />
      </template>
    </section>
  </div>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { getAdminSourceBatches } from '../../api'
import AdminPagination from './AdminPagination.vue'
import { batchStatus, formatAdminTime, formatCount } from './admin-format'

const route = useRoute()
const router = useRouter()
const size = 15
const site = ref(null)
const batches = ref([])
const total = ref(0)
const loading = ref(true)
const error = ref('')
let requestId = 0

const siteCode = computed(() => route.params.siteCode)
const listQuery = computed(() => ({ name: route.query.name, code: route.query.code }))
const page = computed(() => {
  const value = Number(route.query.page)
  return Number.isInteger(value) && value >= 1 && value <= Math.floor(2147483647 / size) ? value : 1
})
const stats = computed(() => [
  { label: '政策总数', value: site.value.policyCount, detail: '按站点政策台账去重' },
  { label: '已下载附件', value: site.value.attachmentCount, detail: '跨批次按文件内容去重' },
  { label: '抓取批次', value: site.value.batchCount, detail: '包含所有任务状态' }
])

function goToPage(value) {
  router.replace({ name: 'AdminSourceSite', params: { siteCode: siteCode.value }, query: { ...listQuery.value, page: value > 1 ? value : undefined } })
}

async function load() {
  const current = ++requestId
  const code = siteCode.value
  if (site.value?.siteCode !== code) site.value = null
  loading.value = true
  error.value = ''
  try {
    const result = await getAdminSourceBatches(code, { limit: size, offset: (page.value - 1) * size })
    if (current !== requestId) return
    site.value = result.site
    batches.value = result.items
    total.value = result.total
    const lastPage = Math.max(1, Math.ceil(total.value / size))
    if (page.value > lastPage) goToPage(lastPage)
  } catch (err) {
    if (current === requestId) error.value = err?.response?.data?.message || '站点详情加载失败'
  } finally {
    if (current === requestId) loading.value = false
  }
}

watch([siteCode, page], load, { immediate: true })
</script>
