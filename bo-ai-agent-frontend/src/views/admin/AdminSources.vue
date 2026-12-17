<template>
  <div>
    <div class="ad-page-head">
      <div>
        <h1>站点列表</h1>
        <p>查询已接入的政策网站，点击「查看」进入站点抓取记录与政策数据。</p>
      </div>
    </div>

    <section class="ad-list-panel" aria-labelledby="sites-heading" :aria-busy="loading">
      <div class="ad-list-head">
        <h2 id="sites-heading">政策分类站点</h2>
        <button type="button" class="ad-btn" :disabled="loading" @click="load">刷新</button>
      </div>
      <form class="ad-query-form" @submit.prevent="search">
        <label>
          站点名称
          <input v-model.trim="draft.name" class="ad-input" type="search" placeholder="请输入站点名称" />
        </label>
        <label>
          站点编码
          <input v-model.trim="draft.code" class="ad-input" type="search" placeholder="请输入站点编码" />
        </label>
        <div class="ad-query-actions">
          <button class="ad-btn primary" type="submit">查询</button>
          <button class="ad-btn" type="button" @click="reset">重置</button>
        </div>
      </form>

      <div v-if="loading" class="ad-list-message" role="status">正在加载站点…</div>
      <div v-else-if="error" class="ad-list-message" role="alert">
        <p>{{ error }}</p>
        <button type="button" class="ad-btn" @click="load">重试</button>
      </div>
      <template v-else>
        <div class="ad-table-wrap">
          <table class="ad-table">
            <thead>
              <tr>
                <th scope="col">站点名称</th>
                <th scope="col">站点编码</th>
                <th scope="col" class="num">政策总量</th>
                <th scope="col" class="num">抓取批次</th>
                <th scope="col">最近采集时间</th>
                <th scope="col">支持状态</th>
                <th scope="col" class="actions">操作</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="site in visibleSites" :key="site.siteCode">
                <td class="ad-record-title">{{ site.name }}</td>
                <td class="ad-cell-muted">{{ site.siteCode }}</td>
                <td class="num">{{ formatCount(site.policyCount) }}</td>
                <td class="num">{{ formatCount(site.batchCount) }}</td>
                <td class="ad-cell-time">{{ formatAdminTime(site.lastCrawledAt) }}</td>
                <td>
                  <span class="ad-status" :data-tone="site.supported ? 'green' : 'slate'">
                    {{ site.supported ? '已接入' : '未接入' }}
                  </span>
                </td>
                <td class="actions">
                  <RouterLink :to="{ name: 'AdminSourceSite', params: { siteCode: site.siteCode } }" :aria-label="`查看${site.name}`">
                    查看
                  </RouterLink>
                </td>
              </tr>
              <tr v-if="!visibleSites.length">
                <td colspan="7" class="ad-empty">{{ sites.length ? '没有符合条件的站点' : '暂无接入站点' }}</td>
              </tr>
            </tbody>
          </table>
        </div>
        <AdminPagination :total="filteredSites.length" :page="page" :size="size" unit="个站点" @change="page = $event" />
      </template>
    </section>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { getAdminSources } from '../../api'
import AdminPagination from './AdminPagination.vue'
import { formatAdminTime, formatCount } from './admin-format'

const sites = ref([])
const loading = ref(true)
const error = ref('')
const page = ref(1)
const size = 15
const draft = reactive({ name: '', code: '' })
const applied = reactive({ name: '', code: '' })

const filteredSites = computed(() => sites.value.filter((site) => {
  const nameHit = !applied.name || `${site.name || ''}`.toLowerCase().includes(applied.name.toLowerCase())
  const codeHit = !applied.code || `${site.siteCode || ''}`.toLowerCase().includes(applied.code.toLowerCase())
  return nameHit && codeHit
}))
const visibleSites = computed(() => filteredSites.value.slice((page.value - 1) * size, page.value * size))

function search() {
  applied.name = draft.name
  applied.code = draft.code
  page.value = 1
}

function reset() {
  draft.name = ''
  draft.code = ''
  search()
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    sites.value = await getAdminSources()
  } catch (err) {
    error.value = err?.response?.data?.message || '站点列表加载失败'
  } finally {
    loading.value = false
  }
}

onMounted(load)
</script>
