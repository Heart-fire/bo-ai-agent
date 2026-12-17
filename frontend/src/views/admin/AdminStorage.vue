<template>
  <div>
    <div class="ad-page-head">
      <div>
        <h1>对象存储</h1>
        <p>MinIO 连接信息与语料对象清单，可在线查看或下载原件</p>
      </div>
      <div class="ad-page-actions">
        <span v-if="!storage.available && !loading" class="ad-warning">
          {{ storage.error || 'MinIO 当前不可用' }}
        </span>
      </div>
    </div>

    <section v-if="loading" class="ad-state">
      <h2>正在加载对象存储信息…</h2>
    </section>
    <section v-else-if="error" class="ad-state">
      <h2>加载失败</h2>
      <p>{{ error }}</p>
      <button type="button" class="ad-btn primary" @click="load">重试</button>
    </section>

    <template v-else>
      <div class="ad-storage-meta">
        <div class="ad-meta-card">
          <span>MinIO 控制台</span>
          <a :href="storage.consoleUrl" target="_blank" rel="noopener noreferrer">
            {{ storage.consoleUrl }} ↗
          </a>
        </div>
        <div class="ad-meta-card">
          <span>API 地址</span>
          <code>{{ storage.endpoint }}</code>
        </div>
        <div class="ad-meta-card">
          <span>Bucket / 前缀</span>
          <code>{{ storage.bucket }} / {{ storage.corpusPrefix }}</code>
        </div>
        <div class="ad-meta-card">
          <span>对象数量 / 总大小</span>
          <strong>
            {{ storage.objectCount || 0 }} 个 ·
            {{ formatBytes(storage.totalBytes || 0) }}
          </strong>
        </div>
      </div>

      <div class="ad-table-wrap">
        <table class="ad-table">
          <thead>
            <tr>
              <th>MinIO 对象键</th>
              <th class="num">大小</th>
              <th class="actions">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="object in storage.objects || []" :key="object.key">
              <td><code>{{ object.key }}</code></td>
              <td class="num">{{ formatBytes(object.size) }}</td>
              <td class="actions">
                <a
                  :href="apiUrl(object.downloadUrl)"
                  target="_blank"
                  rel="noopener noreferrer"
                  >查看</a
                >
                <a :href="downloadUrl(object.downloadUrl)">下载</a>
              </td>
            </tr>
            <tr v-if="!(storage.objects || []).length">
              <td colspan="3" class="ad-empty">MinIO 当前前缀下暂无对象</td>
            </tr>
          </tbody>
        </table>
      </div>
    </template>
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { apiUrl, getAdminOverview } from '../../api'

const loading = ref(true)
const error = ref('')
const overview = ref(null)
const storage = computed(() => overview.value?.storage || {})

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

async function load() {
  loading.value = true
  error.value = ''
  try {
    overview.value = await getAdminOverview()
  } catch (err) {
    error.value = err?.response?.data?.message || '对象存储信息加载失败'
  } finally {
    loading.value = false
  }
}

onMounted(load)
</script>
