<template>
  <div>
    <div class="page-head">
      <div>
        <h1 class="page-title">站点列表</h1>
        <p class="page-sub">按站点查看采集情况，点击「查看」进入站点的抓取记录与政策数据</p>
      </div>
    </div>

    <div class="panel filter-panel">
      <el-form :inline="true" :model="form" class="filter-form" @submit.prevent>
        <el-form-item label="站点名称">
          <el-input v-model.trim="form.name" placeholder="请输入站点名称" clearable @keyup.enter="search" />
        </el-form-item>
        <el-form-item label="站点编码">
          <el-input v-model.trim="form.siteCode" placeholder="请输入站点编码" clearable @keyup.enter="search" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :loading="loading" @click="search">查询</el-button>
          <el-button @click="reset">重置</el-button>
        </el-form-item>
      </el-form>
    </div>

    <div class="panel">
      <el-alert v-if="error" :title="error" type="error" :closable="false" show-icon class="mb-12">
        <template #default>
          <el-button size="small" @click="load">重试</el-button>
        </template>
      </el-alert>

      <el-table v-loading="loading" :data="filteredSites">
        <el-table-column type="index" label="序号" width="70" />
        <el-table-column label="站点名称" min-width="220">
          <template #default="{ row }">
            <span class="cell-title">{{ row.name }}</span>
          </template>
        </el-table-column>
        <el-table-column label="站点编码" min-width="160">
          <template #default="{ row }"><span class="mono">{{ row.siteCode }}</span></template>
        </el-table-column>
        <el-table-column label="政策总量" width="120" align="right">
          <template #default="{ row }"><span class="num-strong">{{ row.policyCount }}</span></template>
        </el-table-column>
        <el-table-column label="抓取批次" width="110" align="right">
          <template #default="{ row }">{{ row.batchCount }}</template>
        </el-table-column>
        <el-table-column label="最近采集时间" width="180">
          <template #default="{ row }">{{ formatTime(row.lastCrawledAt) }}</template>
        </el-table-column>
        <el-table-column label="支持状态" width="110">
          <template #default="{ row }">
            <el-tag :type="row.supported ? 'success' : 'info'" effect="light" size="small">{{ row.supported ? '已接入' : '未接入' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="90" fixed="right">
          <template #default="{ row }">
            <el-button type="primary" link @click.stop="openSite(row)">查看</el-button>
          </template>
        </el-table-column>
        <template #empty>
          <div class="table-empty">{{ loading ? '正在加载…' : '暂无符合条件的站点' }}</div>
        </template>
      </el-table>
    </div>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { collectorApi } from '@/api/collector'
import { formatTime } from '@/utils/format'

const router = useRouter()
const sites = ref([])
const loading = ref(false)
const error = ref('')
const form = reactive({ name: '', siteCode: '' })
const applied = reactive({ name: '', siteCode: '' })

const filteredSites = computed(() => {
  const name = applied.name.toLowerCase()
  const code = applied.siteCode.toLowerCase()
  return sites.value.filter((s) => {
    if (name && !(s.name || '').toLowerCase().includes(name)) return false
    if (code && !(s.siteCode || '').toLowerCase().includes(code)) return false
    return true
  })
})

async function load() {
  loading.value = true
  error.value = ''
  try {
    sites.value = await collectorApi.sites()
  } catch (e) {
    error.value = e.message || '加载站点失败'
  } finally {
    loading.value = false
  }
}

function search() {
  applied.name = form.name
  applied.siteCode = form.siteCode
}

function reset() {
  form.name = ''
  form.siteCode = ''
  search()
}

function openSite(row) {
  if (!row) return
  router.push({ name: 'site-detail', params: { siteCode: row.siteCode } })
}

onMounted(load)
</script>

<style scoped>
.filter-panel {
  margin-bottom: 16px;
  padding: 18px 20px 0;
}

.filter-form :deep(.el-form-item) {
  margin-bottom: 18px;
  margin-right: 20px;
}

.mb-12 {
  margin-bottom: 12px;
}

.panel > .el-alert {
  margin: 12px 20px 0;
}
</style>
