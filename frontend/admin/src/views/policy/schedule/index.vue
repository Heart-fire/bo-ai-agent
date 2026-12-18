<template>
  <div>
    <div class="art-card p-5 max-w-3xl">
      <div class="flex items-center justify-between mb-4">
        <div>
          <h3 class="text-base font-semibold text-g-900 m-0">抓取调度</h3>
          <p class="text-xs text-g-600 mt-1 mb-0">定时抓取、向量自动触发开关与抓取资源控制（由抓取服务持久化）</p>
        </div>
        <ElButton :loading="loading" @click="load">刷新</ElButton>
      </div>
      <ArtForm
        ref="formRef"
        v-model="form"
        :items="formItems"
        label-position="left"
        label-width="170px"
        :span="24"
        :show-reset="false"
        :show-submit="false"
      />
      <p class="text-xs text-g-600 mb-3">
        每页 {{ pageSize }} 条，预计抓取 {{ (form.fullCrawlPages || 0) * pageSize }} 篇；建议关闭「抓取后自动触发向量」，改为抓取完成后在站点页手动开始解析/向量导入。
      </p>
      <p class="text-sm text-g-700 mb-3">
        上次定时执行：{{ lastScheduledDate || '—' }}<template v-if="lastScheduledRunId">（批次 #{{ lastScheduledRunId }}）</template>
      </p>
      <ElButton type="primary" :loading="saving" @click="save">保存配置</ElButton>
    </div>
  </div>
</template>

<script setup lang="ts">
  import { ElMessage } from 'element-plus'
  import ArtForm from '@/components/core/forms/art-form/index.vue'
  import { fetchAdminSchedule, updateAdminSchedule } from '@/api/policy'
  defineOptions({ name: 'PolicySchedule' })
  const loading = ref(false)
  const saving = ref(false)
  const pageSize = ref(15)
  const lastScheduledDate = ref<string | null>(null)
  const lastScheduledRunId = ref<number | null>(null)
  const form = reactive<Record<string, any>>({
    scheduledEnabled: false, scheduleTime: '00:00', fullCrawlPages: 7,
    vectorAutoTrigger: false, maxConcurrentRuns: 2, requestIntervalMs: 200
  })
  const formItems = computed(() => [
    { label: '定时全量抓取', key: 'scheduledEnabled', type: 'switch' },
    { label: '每日执行时间', key: 'scheduleTime', type: 'timepicker', props: { valueFormat: 'HH:mm', format: 'HH:mm', disabled: !form.scheduledEnabled } },
    { label: '全量抓取页数', key: 'fullCrawlPages', type: 'number', props: { min: 1, max: 666 } },
    { label: '抓取后自动触发向量', key: 'vectorAutoTrigger', type: 'switch' },
    { label: '最大并发任务数', key: 'maxConcurrentRuns', type: 'number', props: { min: 1, max: 8 } },
    { label: '请求间隔（毫秒）', key: 'requestIntervalMs', type: 'number', props: { min: 0, max: 60000, step: 50 } }
  ])
  const load = async () => {
    loading.value = true
    try {
      const d = await fetchAdminSchedule()
      form.scheduledEnabled = !!d.scheduledEnabled
      form.scheduleTime = d.scheduleTime || '00:00'
      form.fullCrawlPages = d.fullCrawlPages ?? 7
      form.vectorAutoTrigger = !!d.vectorAutoTrigger
      form.maxConcurrentRuns = d.maxConcurrentRuns ?? 2
      form.requestIntervalMs = d.requestIntervalMs ?? 200
      pageSize.value = d.pageSize ?? 15
      lastScheduledDate.value = d.lastScheduledDate || null
      lastScheduledRunId.value = d.lastScheduledRunId ?? null
    } catch (e: any) { ElMessage.error(e?.message || '加载调度配置失败') } finally { loading.value = false }
  }
  const save = async () => {
    saving.value = true
    try {
      await updateAdminSchedule({
        scheduledEnabled: form.scheduledEnabled,
        scheduleTime: form.scheduleTime || '00:00',
        fullCrawlPages: form.fullCrawlPages,
        vectorAutoTrigger: form.vectorAutoTrigger,
        maxConcurrentRuns: form.maxConcurrentRuns,
        requestIntervalMs: form.requestIntervalMs
      })
      ElMessage.success('调度配置已保存')
      await load()
    } catch (e: any) { ElMessage.error(e?.message || '保存失败') } finally { saving.value = false }
  }
  onMounted(load)
</script>
