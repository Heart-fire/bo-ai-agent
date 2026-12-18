<template>
  <div>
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
      <div class="flex items-center justify-between mb-2">
        <h3 class="text-base font-semibold text-g-900 m-0">运行与模型</h3>
        <ElButton :loading="loading" @click="load">刷新</ElButton>
      </div>
      <p class="text-xs text-g-600 m-0">累计运行指标来自 Redis，统计时间：{{ formatTime(runs.collectedAt) }}</p>
    </div>
    <ElRow :gutter="20">
      <ElCol :xs="24" :lg="12">
        <div v-for="block in blocks" :key="block.title" class="art-card p-5 mb-5">
          <h4 class="text-sm font-semibold text-g-900 mt-0 mb-3">{{ block.title }}</h4>
          <div v-for="item in block.items" :key="item.name" class="flex items-center justify-between py-1.5 text-sm border-b border-dashed border-g-200 last:border-0">
            <span class="text-g-700">{{ item.name }}</span>
            <strong class="text-g-900">{{ item.count }}</strong>
          </div>
          <p v-if="!block.items.length" class="text-xs text-g-500">暂无记录</p>
        </div>
      </ElCol>
    </ElRow>
  </div>
</template>

<script setup lang="ts">
  import { ElMessage } from 'element-plus'
  import { fetchAdminRuns } from '@/api/policy'
  defineOptions({ name: 'PolicyRuns' })
  const runs = ref<any>({})
  const loading = ref(false)
  const cards = computed(() => [
    { label: '累计运行', value: formatNum(runs.value.total), sub: `完成 ${formatNum(runs.value.completed)} · 失败 ${formatNum(runs.value.failed)} · 取消 ${formatNum(runs.value.cancelled)}` },
    { label: '成功率', value: runs.value.successRate == null ? '—' : runs.value.successRate + '%', sub: `被拒绝 ${formatNum(runs.value.rejected)}` },
    { label: '平均耗时', value: formatDuration(runs.value.avgDurationMs), sub: `输出字符 ${formatNum(runs.value.outputChars)}` },
    { label: '指标状态', value: runs.value.metricsAvailable === false ? '不可用' : '正常', sub: runs.value.scopeNote || '' }
  ])
  const blocks = computed(() => [
    { title: '模型调用分布', items: runs.value.models || [] },
    { title: '对话模式分布', items: (runs.value.modes || []).map((m: any) => ({ ...m, name: ({ qa: '快速回答', research: '深度思考', writing: '公文写作' } as any)[m.name] || m.name })) },
    { title: '运行终态分布', items: runs.value.statuses || [] },
    { title: '接口调用分布', items: runs.value.endpoints || [] }
  ])
  const formatNum = (v: any) => Number(v || 0).toLocaleString('zh-CN')
  const formatDuration = (v: any) => {
    const n = Number(v || 0)
    if (!Number.isFinite(n) || n <= 0) return '—'
    if (n < 1000) return `${Math.round(n)} ms`
    if (n < 60000) return `${(n / 1000).toFixed(1)} s`
    return `${(n / 60000).toFixed(1)} min`
  }
  const formatTime = (v: any) => {
    if (!v) return '—'
    const d = new Date(v)
    return Number.isNaN(d.getTime()) ? String(v) : d.toLocaleString('zh-CN')
  }
  const load = async () => {
    loading.value = true
    try { const d = await fetchAdminRuns(); runs.value = d?.runs || {} } catch (e: any) { ElMessage.error(e?.message || '加载运行指标失败') } finally { loading.value = false }
  }
  onMounted(load)
</script>
