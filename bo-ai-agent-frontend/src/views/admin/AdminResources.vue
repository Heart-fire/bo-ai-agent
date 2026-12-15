<template>
  <div>
    <div class="ad-page-head">
      <div>
        <h1>采集与资源</h1>
        <p>采集快照、页面原件与附件（MinIO 已保存对象可查看/下载）</p>
      </div>
      <div class="ad-page-actions">
        <span class="ad-badge">共 {{ captures.length }} 条采集观察</span>
      </div>
    </div>

    <section v-if="loading" class="ad-state">
      <h2>正在加载采集快照…</h2>
    </section>
    <section v-else-if="error" class="ad-state">
      <h2>加载失败</h2>
      <p>{{ error }}</p>
      <button type="button" class="ad-btn primary" @click="load">重试</button>
    </section>

    <div v-else-if="captures.length" class="ad-capture-list">
      <article
        v-for="capture in captures"
        :key="
          capture.sourceId +
          capture.batchId +
          capture.pageUrl +
          capture.observedAt
        "
        class="ad-capture-card"
      >
        <header class="ad-capture-head">
          <h3>{{ capture.title || '（无标题）' }}</h3>
          <div class="ad-capture-meta">
            <code>{{ capture.sourceId }}</code>
            <span>·</span>
            <span>{{ capture.batchId }}</span>
            <span>·</span>
            <span class="ad-badge green">{{ capture.status }}</span>
            <span>·</span>
            <span>{{ formatDate(capture.observedAt) }}</span>
          </div>
          <p>
            页面：
            <a
              :href="capture.pageUrl"
              target="_blank"
              rel="noopener noreferrer"
              >{{ capture.pageUrl }} ↗</a
            >
          </p>
          <p>
            存储位置：<code>{{ capture.datasetRoot }}</code>
          </p>
        </header>
        <div class="ad-capture-body">
          <div v-if="capture.origin" class="ad-resource-row">
            <div class="ad-resource-main">
              <span class="ad-resource-type">页面原件</span>
              <code>{{ capture.origin.key }}</code>
              <span class="ad-resource-meta">
                {{ capture.origin.contentType }} ·
                {{ formatBytes(capture.origin.size) }}
              </span>
            </div>
            <div class="ad-resource-actions">
              <template v-if="capture.origin.available">
                <a
                  :href="apiUrl(capture.origin.downloadUrl)"
                  target="_blank"
                  rel="noopener noreferrer"
                  >查看</a
                >
                <a :href="downloadUrl(capture.origin.downloadUrl)">下载</a>
              </template>
              <span v-else class="ad-warning">文件不存在或未迁移</span>
            </div>
          </div>
          <div v-if="capture.errorMessage" class="ad-error">
            {{ capture.errorMessage }}
          </div>
          <div
            v-for="(attachment, index) in capture.attachments || []"
            :key="attachment.url + index"
            class="ad-resource-row"
          >
            <div class="ad-resource-main">
              <span class="ad-resource-type">附件</span>
              <strong>{{ attachment.anchorText || attachment.url }}</strong>
              <span class="ad-resource-meta">
                {{ attachment.contentType || '未知类型' }} ·
                {{ formatBytes(attachment.size || 0) }} · 下载{{
                  attachment.downloadStatus || '未知'
                }} ·
                <span
                  class="ad-badge"
                  :class="parseBadgeClass(attachment.parseStatus)"
                  >解析 {{ attachment.parseStatus || '待定' }}</span
                >
                <template v-if="attachment.parserRecipe">
                  · 配方 {{ attachment.parserRecipe }}
                </template>
              </span>
              <a
                class="ad-inline-link"
                :href="attachment.url"
                target="_blank"
                rel="noopener noreferrer"
                >{{ attachment.url }} ↗</a
              >
              <p
                v-if="attachment.errorMessage"
                class="ad-warning"
                style="margin: 4px 0 0"
              >
                {{ attachment.errorMessage }}
              </p>
            </div>
            <div class="ad-resource-actions">
              <template v-if="attachment.available">
                <a
                  :href="apiUrl(attachment.downloadUrl)"
                  target="_blank"
                  rel="noopener noreferrer"
                  >查看</a
                >
                <a :href="downloadUrl(attachment.downloadUrl)">下载</a>
              </template>
              <a
                v-if="attachment.markdownUrl"
                :href="downloadUrl(attachment.markdownUrl)"
                >解析 Markdown</a
              >
              <span v-else-if="!attachment.available" class="ad-warning">{{
                attachment.missingReason || '未保存原件'
              }}</span>
            </div>
          </div>
          <p
            v-if="!capture.origin && !(capture.attachments || []).length"
            class="ad-empty"
          >
            暂无原件/附件记录
          </p>
        </div>
      </article>
    </div>
    <section v-else class="ad-state">
      <h2>暂无采集快照</h2>
    </section>
  </div>
</template>

<script setup>
import { onMounted, ref } from 'vue'
import { apiUrl, getAdminOverview } from '../../api'

const loading = ref(true)
const error = ref('')
const captures = ref([])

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

function parseBadgeClass(status) {
  if (status === 'INDEXED') return 'green'
  if (status === 'PARSED') return 'purple'
  if (status === 'NEEDS_EXTERNAL_PARSE') return 'amber'
  if (status === 'REJECTED' || status === 'FAILED') return 'red'
  return 'slate'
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
    const overview = await getAdminOverview()
    captures.value = overview.captures || []
  } catch (err) {
    error.value = err?.response?.data?.message || '采集快照加载失败'
  } finally {
    loading.value = false
  }
}

onMounted(load)
</script>
