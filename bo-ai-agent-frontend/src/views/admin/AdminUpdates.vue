<template>
  <div>
    <div class="ad-page-head">
      <div>
        <h1>政策更新</h1>
        <p>政策变更批次、受影响评测题与定向回归结果（读取 MinIO updates/ 下的报告）</p>
      </div>
      <div class="ad-page-actions">
        <span class="ad-badge">共 {{ updates.length }} 个更新批次</span>
      </div>
    </div>

    <section v-if="loading" class="ad-state">
      <h2>正在加载政策更新记录…</h2>
    </section>
    <section v-else-if="error" class="ad-state">
      <h2>加载失败</h2>
      <p>{{ error }}</p>
      <button type="button" class="ad-btn primary" @click="load">重试</button>
    </section>

    <template v-else>
      <p v-if="data?.error" class="ad-note">{{ data.error }}</p>
      <div v-if="!updates.length" class="ad-empty">
        暂无政策更新记录。执行 apply-update 与 policy-update-eval 后，使用
        publish-update-report 发布报告到 updates/ 目录即可在此查看。
      </div>

      <article v-for="item in updates" :key="item.key" class="ad-card ad-section update-card">
        <div class="ad-card-head">
          <h2>{{ item.batchId || item.key }}</h2>
          <span class="ad-badge" :class="statusTone(item.status)">{{ statusLabel(item.status) }}</span>
        </div>
        <p class="ad-note update-meta">
          <template v-if="item.sourceId">来源 <code>{{ item.sourceId }}</code> · </template>
          <template v-if="item.generatedAt">{{ formatDate(item.generatedAt) }} · </template>
          <code>{{ item.key }}</code>
        </p>
        <p v-if="!item.available" class="ad-error">{{ item.error || '报告不可用' }}</p>

        <template v-else>
          <div class="update-stats">
            <div><strong>{{ formatNumber(item.newCount) }}</strong><span>新增</span></div>
            <div><strong>{{ formatNumber(item.changedCount) }}</strong><span>变更</span></div>
            <div><strong>{{ formatNumber(item.unchangedCount) }}</strong><span>未变</span></div>
            <div><strong>{{ formatNumber(item.affectedCaseCount) }}</strong><span>受影响评测题</span></div>
          </div>

          <p v-if="item.manifestKey" class="update-meta">
            清单：<code>{{ item.manifestKey }}</code>
          </p>

          <template v-if="item.changedItems?.length">
            <h3 class="update-subtitle">变更条目</h3>
            <div class="ad-table-wrap">
              <table class="ad-table">
                <thead>
                  <tr>
                    <th>类型</th>
                    <th>标题</th>
                    <th>文号</th>
                    <th>external_id</th>
                    <th>变更字段</th>
                  </tr>
                </thead>
                <tbody>
                  <tr v-for="changed in item.changedItems" :key="changed.externalId + changed.changeType">
                    <td>
                      <span class="ad-badge" :class="changed.changeType === 'NEW' ? 'green' : 'amber'">
                        {{ changed.changeType }}
                      </span>
                    </td>
                    <td>{{ changed.title || '（无标题）' }}</td>
                    <td>{{ changed.documentNo || '—' }}</td>
                    <td><code>{{ changed.externalId || '—' }}</code></td>
                    <td>
                      <template v-if="changed.changedFields?.length">
                        <code v-for="field in changed.changedFields" :key="field">{{ field }}</code>
                      </template>
                      <template v-else>—</template>
                    </td>
                  </tr>
                </tbody>
              </table>
            </div>
          </template>

          <template v-if="item.affectedCases?.length">
            <h3 class="update-subtitle">受影响评测题</h3>
            <div class="ad-table-wrap">
              <table class="ad-table">
                <thead>
                  <tr>
                    <th>题目</th>
                    <th>分类</th>
                    <th>模式</th>
                    <th>命中依据</th>
                  </tr>
                </thead>
                <tbody>
                  <tr v-for="caseItem in item.affectedCases" :key="caseItem.id">
                    <td><code>{{ caseItem.id }}</code></td>
                    <td>{{ caseItem.category || '—' }}</td>
                    <td>{{ caseItem.mode || '—' }}</td>
                    <td>
                      <span
                        v-for="matched in caseItem.matchedBy || []"
                        :key="matched.marker + matched.externalId"
                        class="ad-badge slate"
                        :title="matched.title"
                      >
                        {{ matched.marker }}
                      </span>
                    </td>
                  </tr>
                </tbody>
              </table>
            </div>
          </template>

          <template v-if="item.comparison?.length">
            <h3 class="update-subtitle">回归对比</h3>
            <div class="ad-table-wrap">
              <table class="ad-table">
                <thead>
                  <tr>
                    <th>题目</th>
                    <th>机械校验</th>
                    <th>引用评审 unsupported/contradicted</th>
                    <th>结论</th>
                  </tr>
                </thead>
                <tbody>
                  <tr v-for="row in item.comparison" :key="row.id">
                    <td><code>{{ row.id }}</code></td>
                    <td>{{ ruleText(row.rule) }}</td>
                    <td>{{ judgeText(row.judge) }}</td>
                    <td>
                      <span
                        class="ad-badge"
                        :class="row.rule?.regressed || row.judge?.regressed ? 'red' : 'green'"
                      >
                        {{ row.rule?.regressed || row.judge?.regressed ? '回退' : '正常' }}
                      </span>
                    </td>
                  </tr>
                </tbody>
              </table>
            </div>
          </template>

          <p class="update-summary">
            机械校验通过：{{ item.summary?.rule?.passedBefore ?? '—' }} → {{ item.summary?.rule?.passedAfter ?? '—' }}
            · 回退 {{ item.summary?.rule?.regressions ?? 0 }}
            <template v-if="item.summary?.judge">
              · 引用支持率 {{ percent(item.summary.judge.supportedRate) }}
              · 引用问题 {{ item.summary.judge.unsupportedOrContradictedBefore ?? '—' }} → {{ item.summary.judge.unsupportedOrContradictedAfter }}
              · 回退 {{ item.summary.judge.regressions }}
            </template>
          </p>
        </template>
      </article>
    </template>
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { getAdminPolicyUpdates } from '../../api'

const loading = ref(true)
const error = ref('')
const data = ref(null)
const updates = computed(() => data.value?.updates || [])

async function load() {
  loading.value = true
  error.value = ''
  try {
    data.value = await getAdminPolicyUpdates()
  } catch (e) {
    error.value = e?.response?.data?.message || e?.message || '加载失败'
  } finally {
    loading.value = false
  }
}

function formatNumber(value) {
  return Number(value || 0).toLocaleString('zh-CN')
}

function formatDate(value) {
  if (!value) return '—'
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? value : date.toLocaleString('zh-CN')
}

function percent(value) {
  if (value == null) return '—'
  return `${(Number(value) * 100).toFixed(1)}%`
}

function statusLabel(status) {
  return { ok: '回归通过', regression: '发现回退', 'no-affected-cases': '未命中评测题' }[status] || status || '未知'
}

function statusTone(status) {
  return status === 'ok' ? 'green' : status === 'regression' ? 'red' : status === 'no-affected-cases' ? 'amber' : 'slate'
}

function beforeAfter(before, after, format = (v) => v) {
  return `${before == null ? '—' : format(before)} → ${after == null ? '—' : format(after)}`
}

function ruleText(rule) {
  if (!rule) return '—'
  const pass = (value) => (value === true ? '通过' : value === false ? '失败' : '—')
  return beforeAfter(rule.beforePass, rule.afterPass, pass)
}

function countBad(before, after) {
  const bad = (value) => (value == null ? '—' : (value.unsupported || 0) + (value.contradicted || 0))
  return beforeAfter(before, after, bad)
}

function judgeText(judge) {
  if (!judge || (!judge.before && !judge.after)) return '—'
  return countBad(judge.before, judge.after)
}

onMounted(load)
</script>

<style scoped>
.update-card {
  margin-bottom: 16px;
}
.update-meta {
  margin: 6px 0;
  font-size: 12px;
  color: #64748b;
}
.update-stats {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(110px, 1fr));
  gap: 10px;
  margin: 14px 0;
}
.update-stats div {
  padding: 10px 12px;
  border: 1px solid #eef2f7;
  border-radius: 10px;
  background: #f8fafc;
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.update-stats strong {
  font-size: 18px;
  color: #1e293b;
}
.update-stats span {
  font-size: 11px;
  color: #64748b;
}
.update-subtitle {
  margin: 16px 0 8px;
  font-size: 13px;
  color: #334155;
}
.update-summary {
  margin: 12px 0 0;
  font-size: 12px;
  color: #475569;
}
.ad-badge + .ad-badge {
  margin-left: 4px;
}
</style>
