<template>
  <div>
    <div class="ad-page-head">
      <div>
        <h1>数据源管理</h1>
        <p>查询已接入的政策网站，查看站点数据和抓取记录。</p>
      </div>
    </div>

    <section class="ad-list-panel" aria-labelledby="sites-heading" :aria-busy="loading">
      <div class="ad-list-head">
        <h2 id="sites-heading">网站列表</h2>
        <button type="button" class="ad-btn" :disabled="loading" @click="load">刷新</button>
      </div>
      <form class="ad-query-form" @submit.prevent="search">
        <label>
          网站名称
          <input v-model.trim="draft.name" class="ad-input" type="search" placeholder="输入站点名称或域名" />
        </label>
        <label>
          站点编码
          <input v-model.trim="draft.code" class="ad-input" type="search" placeholder="输入站点编码" />
        </label>
        <div class="ad-query-actions">
          <button class="ad-btn primary" type="submit">查询</button>
          <button class="ad-btn" type="button" @click="reset">重置</button>
        </div>
      </form>

      <div v-if="loading" class="ad-list-message" role="status">正在加载网站…</div>
      <div v-else-if="error" class="ad-list-message" role="alert">
        <p>{{ error }}</p>
        <button type="button" class="ad-btn" @click="load">重试</button>
      </div>
      <template v-else>
        <div class="ad-table-wrap">
          <table class="ad-table">
            <thead>
              <tr>
                <th scope="col">网站名称</th>
                <th scope="col">站点编码</th>
                <th scope="col">网站首页</th>
                <th scope="col" class="num">政策总数</th>
                <th scope="col">最近抓取</th>
                <th scope="col" class="actions">操作</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="site in visibleSites" :key="site.siteCode">
                <td class="ad-record-title">{{ site.name }}</td>
                <td class="ad-cell-muted">{{ site.siteCode }}</td>
                <td><a :href="site.homeUrl" target="_blank" rel="noopener noreferrer">{{ site.homeUrl }}</a></td>
                <td class="num">{{ formatCount(site.policyCount) }}</td>
                <td class="ad-cell-time">{{ formatAdminTime(site.lastCrawledAt) }}</td>
                <td class="actions">
                  <RouterLink :to="{ name: 'AdminSourceSite', params: { siteCode: site.siteCode }, query: route.query }" :aria-label="`查看${site.name}`">
                    查看
                  </RouterLink>
                </td>
              </tr>
              <tr v-if="!visibleSites.length">
                <td colspan="6" class="ad-empty">{{ sites.length ? '没有符合条件的网站' : '暂无数据源' }}</td>
              </tr>
            </tbody>
          </table>
        </div>
        <AdminPagination :total="filteredSites.length" :page="page" :size="size" unit="个网站" @change="page = $event" />
      </template>
    </section>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { getAdminSources } from '../../api'
import AdminPagination from './AdminPagination.vue'
import { formatAdminTime, formatCount } from './admin-format'

const route = useRoute()
const router = useRouter()
const sites = ref([])
const loading = ref(true)
const error = ref('')
const page = ref(1)
const size = 15
const draft = reactive({ name: '', code: '' })

const name = computed(() => typeof route.query.name === 'string' ? route.query.name : '')
const code = computed(() => typeof route.query.code === 'string' ? route.query.code : '')
const filteredSites = computed(() => sites.value.filter((site) =>
  `${site.name} ${site.homeUrl}`.toLowerCase().includes(name.value.toLowerCase()) &&
  site.siteCode.toLowerCase().includes(code.value.toLowerCase())
))
const visibleSites = computed(() => filteredSites.value.slice((page.value - 1) * size, page.value * size))

watch([name, code], ([currentName, currentCode]) => {
  Object.assign(draft, { name: currentName, code: currentCode })
  page.value = 1
}, { immediate: true })

function search() {
  page.value = 1
  router.replace({ name: 'AdminSources', query: { name: draft.name || undefined, code: draft.code || undefined } })
}

function reset() {
  Object.assign(draft, { name: '', code: '' })
  search()
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    sites.value = await getAdminSources()
    page.value = Math.min(page.value, Math.max(1, Math.ceil(filteredSites.value.length / size)))
  } catch (err) {
    error.value = err?.response?.data?.message || '网站列表加载失败'
  } finally {
    loading.value = false
  }
}

onMounted(load)
</script>
