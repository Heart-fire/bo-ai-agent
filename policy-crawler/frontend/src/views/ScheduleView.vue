<template>
  <div>
    <div class="page-head">
      <div>
        <h1 class="page-title">调度管理</h1>
        <p class="page-sub">配置定时全量抓取、抓取完成后自动触发向量，以及抓取并发与请求间隔</p>
      </div>
    </div>

    <el-alert v-if="error" :title="error" type="error" :closable="false" show-icon class="mb-16">
      <template #default>
        <el-button size="small" @click="load">重试</el-button>
      </template>
    </el-alert>

    <div class="panel form-panel" v-loading="loading">
      <el-form label-width="150px" @submit.prevent>
        <div class="section-title">定时全量抓取</div>
        <el-form-item label="开启定时抓取">
          <el-switch v-model="form.scheduledEnabled" />
          <span class="field-hint">开启后每天到达执行时间自动发起一次全量抓取，触发方式记为「定时」</span>
        </el-form-item>
        <el-form-item label="执行时间">
          <el-time-picker
            v-model="form.scheduleTime"
            format="HH:mm"
            value-format="HH:mm"
            placeholder="选择时间"
            :disabled="!form.scheduledEnabled"
            :clearable="false"
            style="width: 180px"
          />
          <span class="field-hint">每天固定时刻执行（默认 00:00）</span>
        </el-form-item>
        <el-form-item label="抓取页数">
          <el-input-number v-model="form.fullCrawlPages" :min="1" :max="666" :step="1" style="width: 160px" />
          <span class="field-hint">每页约 {{ pageSize }} 条，本次约抓取 <b>{{ form.fullCrawlPages * pageSize }}</b> 条（默认 7 页 ≈ 100 条）</span>
        </el-form-item>

        <div class="section-title">向量触发</div>
        <el-form-item label="抓完自动触发向量">
          <el-switch v-model="form.vectorAutoTrigger" />
          <span class="field-hint">开启后抓取成功自动触发向量入库；关闭时仍可在批次详情手动点击「触发向量更新」</span>
        </el-form-item>

        <div class="section-title">资源控制</div>
        <el-form-item label="并发任务数">
          <el-input-number v-model="form.maxConcurrentRuns" :min="1" :max="8" :step="1" style="width: 160px" />
          <span class="field-hint">抓取线程池并发上限；同一站点同一时间仍只允许一个运行中任务</span>
        </el-form-item>
        <el-form-item label="请求间隔（毫秒）">
          <el-input-number v-model="form.requestIntervalMs" :min="0" :max="60000" :step="50" style="width: 160px" />
          <span class="field-hint">每次请求目标站点前等待的时间，保存后立即生效（默认 200 毫秒）</span>
        </el-form-item>

        <el-form-item>
          <el-button type="primary" :loading="saving" @click="save">保存配置</el-button>
          <el-button :disabled="saving" @click="load">放弃修改</el-button>
        </el-form-item>
      </el-form>

      <div class="foot-meta" v-if="lastScheduledDate">
        上次定时触发：{{ lastScheduledDate }}
        <template v-if="lastScheduledRunId">（批次 #{{ lastScheduledRunId }}）</template>
      </div>
    </div>
  </div>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { collectorApi } from '@/api/collector'

const loading = ref(false)
const saving = ref(false)
const error = ref('')
const pageSize = ref(15)
const lastScheduledDate = ref(null)
const lastScheduledRunId = ref(null)

const form = reactive({
  scheduledEnabled: false,
  scheduleTime: '00:00',
  fullCrawlPages: 7,
  vectorAutoTrigger: false,
  maxConcurrentRuns: 2,
  requestIntervalMs: 200
})

function apply(data) {
  if (!data) return
  form.scheduledEnabled = !!data.scheduledEnabled
  form.scheduleTime = data.scheduleTime || '00:00'
  form.fullCrawlPages = data.fullCrawlPages ?? 7
  form.vectorAutoTrigger = !!data.vectorAutoTrigger
  form.maxConcurrentRuns = data.maxConcurrentRuns ?? 2
  form.requestIntervalMs = data.requestIntervalMs ?? 200
  pageSize.value = data.pageSize ?? 15
  lastScheduledDate.value = data.lastScheduledDate || null
  lastScheduledRunId.value = data.lastScheduledRunId || null
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    apply(await collectorApi.schedule())
  } catch (e) {
    error.value = e.message || '加载调度配置失败'
  } finally {
    loading.value = false
  }
}

async function save() {
  saving.value = true
  try {
    const data = await collectorApi.updateSchedule({
      scheduledEnabled: form.scheduledEnabled,
      scheduleTime: form.scheduleTime || '00:00',
      fullCrawlPages: form.fullCrawlPages,
      vectorAutoTrigger: form.vectorAutoTrigger,
      maxConcurrentRuns: form.maxConcurrentRuns,
      requestIntervalMs: form.requestIntervalMs
    })
    apply(data)
    ElMessage.success('配置已保存')
  } catch (e) {
    ElMessage.error(e.message || '保存配置失败')
  } finally {
    saving.value = false
  }
}

onMounted(load)
</script>

<style scoped>
.mb-16 {
  margin-bottom: 16px;
}

.form-panel {
  max-width: 920px;
  padding: 8px 24px 24px;
}

.section-title {
  margin: 20px 0 14px;
  padding-left: 10px;
  font-size: 14px;
  font-weight: 600;
  color: #111827;
  border-left: 3px solid #3b82f6;
}

.field-hint {
  margin-left: 12px;
  font-size: 12px;
  line-height: 1.5;
  color: #9ca3af;
}

.foot-meta {
  margin-top: 8px;
  padding-top: 14px;
  font-size: 12px;
  color: #9ca3af;
  border-top: 1px solid #f1f3f7;
}
</style>
