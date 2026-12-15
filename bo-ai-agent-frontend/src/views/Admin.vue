<template>
  <div class="admin-page">
    <header class="admin-header">
      <div class="admin-brand">
        <img src="/logo.svg" alt="" width="34" height="34" />
        <div>
          <strong>政策通 · 管理后台</strong>
          <small>数据资源与存储检查</small>
        </div>
      </div>
      <div class="admin-header-actions">
        <button type="button" class="admin-btn" @click="load">刷新</button>
        <RouterLink to="/" class="admin-btn primary">返回对话</RouterLink>
      </div>
    </header>

    <main class="admin-main">
      <section v-if="loading" class="admin-state">正在加载管理后台数据…</section>
      <section v-else-if="state === 'unauth'" class="admin-state">
        <h1>请先登录管理员账号</h1>
        <p>管理后台仅对管理员开放。请回到首页登录管理员账号后再访问。</p>
        <RouterLink to="/" class="admin-btn primary">返回首页登录</RouterLink>
      </section>
      <section v-else-if="state === 'forbidden'" class="admin-state">
        <h1>需要管理员权限</h1>
        <p>当前账号 {{ user?.username }} 不是管理员，无法访问数据资源。</p>
        <RouterLink to="/" class="admin-btn primary">返回对话</RouterLink>
      </section>
      <section v-else-if="error" class="admin-state">
        <h1>加载失败</h1>
        <p>{{ error }}</p>
        <button type="button" class="admin-btn primary" @click="load">重试</button>
      </section>

      <template v-else-if="overview">
        <section class="admin-section">
          <div class="section-heading">
            <h2>数据概览</h2>
            <span>当前管理员：{{ user?.username }}</span>
          </div>
          <div class="stat-grid">
            <div v-for="item in statItems" :key="item.key" class="stat-card">
              <span class="stat-label">{{ item.label }}</span>
              <strong class="stat-value">{{ item.value }}</strong>
            </div>
          </div>
        </section>

        <section class="admin-section">
          <div class="section-heading">
            <h2>存储服务</h2>
            <span v-if="!storage.available" class="admin-warning">{{
              storage.error || 'MinIO 当前不可用'
            }}</span>
          </div>
          <div class="storage-card">
            <div class="storage-meta">
              <div>
                <span>MinIO 控制台</span>
                <a
                  :href="storage.consoleUrl"
                  target="_blank"
                  rel="noopener noreferrer"
                  >{{ storage.consoleUrl }} ↗</a
                >
              </div>
              <div>
                <span>API 地址</span>
                <code>{{ storage.endpoint }}</code>
              </div>
              <div>
                <span>Bucket / 前缀</span>
                <code>{{ storage.bucket }} / {{ storage.corpusPrefix }}</code>
              </div>
              <div>
                <span>对象数量 / 总大小</span>
                <strong
                  >{{ storage.objectCount || 0 }} 个 ·
                  {{ formatBytes(storage.totalBytes || 0) }}</strong
                >
              </div>
            </div>
            <div class="table-wrap">
              <table class="admin-table">
                <thead>
                  <tr>
                    <th>MinIO 对象键</th>
                    <th class="num">大小</th>
                    <th class="actions">操作</th>
                  </tr>
                </thead>
                <tbody>
                  <tr
                    v-for="object in storage.objects || []"
                    :key="object.key"
                  >
                    <td><code>{{ object.key }}</code></td>
                    <td class="num">{{ formatBytes(object.size) }}</td>
                    <td class="actions">
                      <a
                        :href="objectUrl(object.downloadUrl)"
                        target="_blank"
                        rel="noopener noreferrer"
                        >查看</a
                      >
                      <a :href="downloadUrl(object.downloadUrl)">下载</a>
                    </td>
                  </tr>
                  <tr v-if="!(storage.objects || []).length">
                    <td colspan="3" class="empty-cell">
                      MinIO 当前前缀下暂无对象
                    </td>
                  </tr>
                </tbody>
              </table>
            </div>
          </div>
        </section>

        <section class="admin-section">
          <div class="section-heading">
            <h2>知识库文档</h2>
            <span>已发布 {{ overview.documents?.length || 0 }} 篇</span>
          </div>
          <div class="table-wrap">
            <table class="admin-table">
              <thead>
                <tr>
                  <th>文档标题</th>
                  <th>来源</th>
                  <th class="num">片段</th>
                  <th>状态</th>
                  <th>网页标注发布日期</th>
                  <th>官方链接</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="doc in overview.documents || []" :key="doc.url + doc.title">
                  <td>{{ doc.title }}</td>
                  <td><code>{{ doc.sourceId }}</code></td>
                  <td class="num">{{ doc.chunks }}</td>
                  <td><span class="status-tag">{{ doc.status }}</span></td>
                  <td>{{ doc.publishedAt || '未知' }}</td>
                  <td>
                    <a
                      v-if="doc.url"
                      :href="doc.url"
                      target="_blank"
                      rel="noopener noreferrer"
                      >打开官网 ↗</a
                    >
                    <span v-else>—</span>
                  </td>
                </tr>
                <tr v-if="!(overview.documents || []).length">
                  <td colspan="6" class="empty-cell">暂无已发布文档</td>
                </tr>
              </tbody>
            </table>
          </div>
        </section>

        <section class="admin-section">
          <div class="section-heading">
            <h2>采集快照、原件与附件</h2>
            <span>共 {{ overview.captures?.length || 0 }} 条采集观察</span>
          </div>
          <div class="capture-list">
            <article
              v-for="capture in overview.captures || []"
              :key="capture.sourceId + capture.batchId + capture.pageUrl + capture.observedAt"
              class="capture-card"
            >
              <header class="capture-head">
                <div>
                  <h3>{{ capture.title || '（无标题）' }}</h3>
                  <p>
                    <code>{{ capture.sourceId }}</code>
                    <span>·</span>
                    <span>{{ capture.batchId }}</span>
                    <span>·</span>
                    <span class="status-tag">{{ capture.status }}</span>
                    <span>·</span>
                    <span>{{ formatDate(capture.observedAt) }}</span>
                  </p>
                  <p class="capture-url">
                    页面：
                    <a
                      :href="capture.pageUrl"
                      target="_blank"
                      rel="noopener noreferrer"
                      >{{ capture.pageUrl }} ↗</a
                    >
                  </p>
                  <p class="capture-url">
                    存储位置：<code>{{ capture.datasetRoot }}</code>
                  </p>
                </div>
              </header>
              <div class="capture-body">
                <div v-if="capture.origin" class="resource-row">
                  <div class="resource-main">
                    <span class="resource-type">页面原件</span>
                    <code>{{ capture.origin.key }}</code>
                    <span class="resource-meta"
                      >{{ capture.origin.contentType }} ·
                      {{ formatBytes(capture.origin.size) }}</span
                    >
                  </div>
                  <div class="resource-actions">
                    <template v-if="capture.origin.available">
                      <a
                        :href="objectUrl(capture.origin.downloadUrl)"
                        target="_blank"
                        rel="noopener noreferrer"
                        >查看</a
                      >
                      <a :href="downloadUrl(capture.origin.downloadUrl)">下载</a>
                    </template>
                    <span v-else class="admin-warning">文件不存在或未迁移</span>
                  </div>
                </div>
                <div v-if="capture.errorMessage" class="capture-error">
                  {{ capture.errorMessage }}
                </div>
                <div
                  v-for="(attachment, index) in capture.attachments || []"
                  :key="attachment.url + index"
                  class="resource-row"
                >
                  <div class="resource-main">
                    <span class="resource-type">附件</span>
                    <strong>{{ attachment.anchorText || attachment.url }}</strong>
                    <span class="resource-meta">
                      {{ attachment.contentType || '未知类型' }} ·
                      {{ formatBytes(attachment.size || 0) }} · 下载{{
                        attachment.downloadStatus || '未知'
                      }} · 解析{{ attachment.parseStatus || '待定' }}
                    </span>
                    <a
                      class="resource-link"
                      :href="attachment.url"
                      target="_blank"
                      rel="noopener noreferrer"
                      >{{ attachment.url }} ↗</a
                    >
                  </div>
                  <div class="resource-actions">
                    <template v-if="attachment.available">
                      <a
                        :href="objectUrl(attachment.downloadUrl)"
                        target="_blank"
                        rel="noopener noreferrer"
                        >查看</a
                      >
                      <a :href="downloadUrl(attachment.downloadUrl)">下载</a>
                    </template>
                    <span v-else class="admin-warning">{{
                      attachment.missingReason || '未保存原件'
                    }}</span>
                  </div>
                </div>
                <p
                  v-if="
                    !capture.origin && !(capture.attachments || []).length
                  "
                  class="empty-cell"
                >
                  暂无原件/附件记录
                </p>
              </div>
            </article>
          </div>
        </section>
      </template>
    </main>
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { useHead } from '@vueuse/head'
import { getAdminOverview, getCurrentUser, apiUrl } from '../api'

useHead({ title: '管理后台 - 政策通' })

const loading = ref(true)
const error = ref('')
const state = ref('ok')
const user = ref(null)
const overview = ref(null)
const statMeta = [
  ['documents', '知识库文档'],
  ['versions', '内容版本'],
  ['chunks', '知识片段'],
  ['embeddings', '向量'],
  ['captures', '采集快照'],
  ['indexedDocuments', '已发布索引'],
  ['users', '注册用户'],
  ['conversations', '账号会话'],
  ['messages', '会话消息'],
  ['favoriteCollections', '收藏集'],
  ['feedback', '回答反馈'],
  ['authEvents', '认证审计事件'],
  ['ingestTasks', '验收任务']
]

const storage = computed(() => overview.value?.storage || {})
const statItems = computed(() => {
  const stats = overview.value?.stats || {}
  return statMeta.map(([key, label]) => ({
    key,
    label,
    value: stats[key] ?? 0
  }))
})

function objectUrl(path) {
  return apiUrl(path)
}

function downloadUrl(path) {
  if (!path) return ''
  return apiUrl(`${path}${path.includes('?') ? '&' : '?'}download=true`)
}

function formatBytes(bytes) {
  const value = Number(bytes || 0)
  if (value < 1024) return `${value} B`
  if (value < 1024 * 1024) return `${(value / 1024).toFixed(1)} KB`
  return `${(value / 1024 / 1024).toFixed(2)} MB`
}

function formatDate(value) {
  if (!value) return '—'
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? value : date.toLocaleString('zh-CN')
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    const me = await getCurrentUser()
    if (!me?.authenticated) {
      state.value = 'unauth'
      user.value = null
      return
    }
    user.value = me
    if (me.role !== 'ADMIN') {
      state.value = 'forbidden'
      return
    }
    state.value = 'ok'
    overview.value = await getAdminOverview()
  } catch (err) {
    if (err?.response?.status === 401) state.value = 'unauth'
    else if (err?.response?.status === 403) state.value = 'forbidden'
    else error.value = err?.response?.data?.message || '管理后台数据加载失败'
  } finally {
    loading.value = false
  }
}

onMounted(load)
</script>

<style scoped>
.admin-page {
  min-height: 100vh;
  background: #f8f9fc;
  color: #1e293b;
}
.admin-header {
  position: sticky;
  top: 0;
  z-index: 20;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 14px 32px;
  background: rgba(255, 255, 255, 0.94);
  backdrop-filter: blur(10px);
  border-bottom: 1px solid #e5e9f1;
}
.admin-brand {
  display: flex;
  align-items: center;
  gap: 12px;
}
.admin-brand img {
  border-radius: 9px;
}
.admin-brand strong {
  display: block;
  font-size: 15px;
  color: #0f172a;
}
.admin-brand small {
  font-size: 11px;
  color: #94a3b8;
}
.admin-header-actions {
  display: flex;
  gap: 10px;
}
.admin-btn {
  padding: 8px 14px;
  border-radius: 9px;
  border: 1px solid #e5e9f1;
  background: #fff;
  color: #475569;
  font-size: 12px;
  text-decoration: none;
  cursor: pointer;
}
.admin-btn:hover {
  border-color: #93b4f5;
  color: #2563eb;
}
.admin-btn.primary {
  background: #2563eb;
  border-color: #2563eb;
  color: #fff;
}
.admin-btn.primary:hover {
  background: #1d4ed8;
  color: #fff;
}
.admin-main {
  max-width: 1180px;
  margin: 0 auto;
  padding: 28px 24px 56px;
}
.admin-state {
  background: #fff;
  border: 1px solid #e5e9f1;
  border-radius: 16px;
  padding: 56px 24px;
  text-align: center;
  display: grid;
  gap: 12px;
  justify-items: center;
}
.admin-state h1 {
  margin: 0;
  font-size: 20px;
}
.admin-state p {
  margin: 0;
  color: #64748b;
  font-size: 13px;
}
.admin-section {
  margin-bottom: 28px;
}
.section-heading {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 12px;
}
.section-heading h2 {
  margin: 0;
  font-size: 17px;
  color: #0f172a;
}
.section-heading span {
  font-size: 12px;
  color: #94a3b8;
}
.stat-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(150px, 1fr));
  gap: 12px;
}
.stat-card {
  padding: 16px;
  border-radius: 12px;
  background: #fff;
  border: 1px solid #e5e9f1;
}
.stat-label {
  display: block;
  font-size: 12px;
  color: #64748b;
}
.stat-value {
  display: block;
  margin-top: 6px;
  font-size: 24px;
  color: #0f172a;
  font-weight: 700;
}
.storage-card {
  background: #fff;
  border: 1px solid #e5e9f1;
  border-radius: 14px;
  overflow: hidden;
}
.storage-meta {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(230px, 1fr));
  gap: 14px;
  padding: 18px 20px;
  border-bottom: 1px solid #eef2f7;
}
.storage-meta div {
  display: flex;
  flex-direction: column;
  gap: 4px;
  font-size: 12px;
}
.storage-meta span {
  color: #94a3b8;
  font-size: 11px;
}
.storage-meta a {
  color: #2563eb;
  word-break: break-all;
}
code {
  font-family: 'SFMono-Regular', Consolas, monospace;
  font-size: 12px;
  color: #334155;
  background: #f1f5f9;
  padding: 1px 5px;
  border-radius: 4px;
  word-break: break-all;
}
.table-wrap {
  overflow-x: auto;
  background: #fff;
  border: 1px solid #e5e9f1;
  border-radius: 14px;
}
.storage-card .table-wrap {
  border: 0;
  border-radius: 0;
}
.admin-table {
  width: 100%;
  border-collapse: collapse;
  font-size: 12px;
}
.admin-table th,
.admin-table td {
  padding: 11px 14px;
  text-align: left;
  border-bottom: 1px solid #eef2f7;
  vertical-align: top;
}
.admin-table th {
  background: #f8fafc;
  color: #64748b;
  font-weight: 600;
  white-space: nowrap;
}
.admin-table tr:last-child td {
  border-bottom: 0;
}
.admin-table .num {
  text-align: right;
  white-space: nowrap;
}
.admin-table .actions {
  white-space: nowrap;
}
.admin-table a {
  color: #2563eb;
}
.admin-table a + a {
  margin-left: 10px;
}
.empty-cell {
  text-align: center !important;
  color: #94a3b8;
  padding: 20px !important;
}
.status-tag {
  display: inline-block;
  padding: 2px 8px;
  border-radius: 999px;
  background: #eaf1ff;
  color: #2563eb;
  font-size: 11px;
}
.capture-list {
  display: grid;
  gap: 14px;
}
.capture-card {
  background: #fff;
  border: 1px solid #e5e9f1;
  border-radius: 14px;
  overflow: hidden;
}
.capture-head {
  padding: 16px 18px 12px;
  border-bottom: 1px solid #eef2f7;
}
.capture-head h3 {
  margin: 0 0 6px;
  font-size: 14px;
  color: #0f172a;
  line-height: 1.5;
}
.capture-head p {
  margin: 4px 0 0;
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  color: #64748b;
}
.capture-url a,
.resource-link {
  color: #2563eb;
  word-break: break-all;
}
.capture-body {
  padding: 8px 18px 12px;
  display: grid;
  gap: 8px;
}
.resource-row {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  padding: 10px 0;
  border-bottom: 1px solid #f1f5f9;
}
.resource-row:last-child {
  border-bottom: 0;
}
.resource-main {
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 4px;
  font-size: 12px;
}
.resource-type {
  align-self: flex-start;
  padding: 1px 7px;
  border-radius: 5px;
  background: #eaf1ff;
  color: #2563eb;
  font-size: 11px;
}
.resource-meta {
  color: #94a3b8;
  font-size: 11px;
}
.resource-actions {
  flex-shrink: 0;
  display: flex;
  gap: 10px;
  font-size: 12px;
  white-space: nowrap;
}
.resource-actions a {
  color: #2563eb;
}
.admin-warning {
  color: #d97706;
  font-size: 12px;
}
.capture-error {
  color: #dc2626;
  font-size: 12px;
}
@media (max-width: 760px) {
  .admin-header {
    padding: 12px 16px;
  }
  .admin-main {
    padding: 18px 14px 40px;
  }
  .resource-row {
    flex-direction: column;
    gap: 6px;
  }
  .section-heading {
    flex-direction: column;
    align-items: flex-start;
    gap: 4px;
  }
}
</style>
