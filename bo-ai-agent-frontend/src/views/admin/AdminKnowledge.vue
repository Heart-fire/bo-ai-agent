<template>
  <div>
    <template v-if="selectedId">
      <RouterLink :to="{ name: 'AdminKnowledge' }" class="ad-back">返回文档列表</RouterLink>
      <section v-if="chunkLoading" class="ad-state">
        <h2>正在加载文档片段…</h2>
      </section>
      <section v-else-if="chunkError" class="ad-state">
        <h2>加载失败</h2>
        <p>{{ chunkError }}</p>
        <button type="button" class="ad-btn primary" @click="loadChunks(selectedId)">
          重试
        </button>
      </section>
      <template v-else-if="chunkData">
        <h1 class="ad-doc-title">{{ chunkData.document?.title || '（无标题）' }}</h1>
        <div class="ad-doc-meta">
          <span>来源 <code>{{ chunkData.document?.sourceId }}</code></span>
          <span>版本 ID <code>{{ chunkData.document?.versionId }}</code></span>
          <span>解析配方 <code>{{ chunkData.document?.parserRecipe }}</code></span>
          <span>片段数 {{ chunkData.chunks?.length || 0 }}</span>
          <a
            v-if="chunkData.document?.url"
            :href="chunkData.document.url"
            target="_blank"
            rel="noopener noreferrer"
            >打开官网 ↗</a
          >
        </div>
        <div v-if="chunkData.chunks?.length" class="ad-chunk-list">
          <article
            v-for="chunk in chunkData.chunks"
            :key="chunk.id"
            class="ad-chunk"
          >
            <header class="ad-chunk-head">
              <span class="ad-chunk-ordinal">#{{ chunk.ordinal }}</span>
              <span class="ad-badge" :class="kindTone(chunk.kind)">{{
                chunk.kind
              }}</span>
              <span>位置 <code>{{ chunk.location }}</code></span>
              <span>块 <code>{{ chunk.blockId }}</code></span>
            </header>
            <p class="ad-chunk-text">{{ chunk.text }}</p>
          </article>
        </div>
        <section v-else class="ad-state">
          <h2>该文档暂无片段</h2>
        </section>
      </template>
    </template>

    <template v-else>
      <div class="ad-page-head">
        <div>
          <h1>知识库</h1>
          <p>浏览已发布文档，查看片段和原文来源。</p>
        </div>
      </div>

      <section class="ad-list-panel" aria-labelledby="documents-heading" :aria-busy="loading">
        <div class="ad-list-head">
          <h2 id="documents-heading">文档列表</h2>
          <form class="ad-list-tools" @submit.prevent="search">
            <input
              v-model.trim="draft"
              class="ad-input"
              type="search"
              aria-label="搜索文档标题或来源"
              placeholder="搜索文档标题或来源"
            />
            <button type="submit" class="ad-btn primary">搜索</button>
            <select v-model="source" class="ad-input" aria-label="文档来源" @change="page = 1">
              <option value="">全部来源</option>
              <option v-for="item in sources" :key="item" :value="item">{{ item }}</option>
            </select>
            <button type="button" class="ad-btn" :disabled="loading" @click="load">刷新</button>
          </form>
        </div>

        <div v-if="loading" class="ad-list-message" role="status">正在加载知识库文档…</div>
        <div v-else-if="error" class="ad-list-message" role="alert">
          <p>{{ error }}</p>
          <button type="button" class="ad-btn" @click="load">重试</button>
        </div>

        <template v-else>
          <div class="ad-table-wrap">
            <table class="ad-table ad-document-table">
              <thead>
                <tr>
                  <th scope="col">文档</th>
                  <th scope="col">来源</th>
                  <th scope="col">状态</th>
                  <th scope="col" class="num">片段数</th>
                  <th scope="col">发布日期</th>
                  <th scope="col" class="actions">操作</th>
                </tr>
              </thead>
              <tbody>
                <tr v-for="doc in visibleDocuments" :key="doc.versionId">
                  <td>
                    <RouterLink class="ad-document-link" :to="{ query: { doc: doc.versionId } }">
                      <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linejoin="round" aria-hidden="true">
                        <path d="M6 3h8l4 4v14H6zM14 3v5h4M9 12h6m-6 4h6" />
                      </svg>
                      <span>{{ doc.title || '（无标题）' }}</span>
                    </RouterLink>
                  </td>
                  <td class="ad-cell-muted">{{ doc.sourceId || '—' }}</td>
                  <td><span class="ad-status" data-tone="green">已发布</span></td>
                  <td class="num">{{ doc.chunks }}</td>
                  <td class="ad-cell-time">{{ formatPublishedDate(doc.publishedAt) }}</td>
                  <td class="actions">
                    <RouterLink :to="{ query: { doc: doc.versionId } }">查看片段</RouterLink>
                    <a v-if="doc.url" :href="doc.url" target="_blank" rel="noopener noreferrer">官网 ↗</a>
                  </td>
                </tr>
                <tr v-if="!visibleDocuments.length">
                  <td colspan="6" class="ad-empty">{{ documents.length ? '没有匹配的文档' : '暂无已发布文档' }}</td>
                </tr>
              </tbody>
            </table>
          </div>
          <AdminPagination :total="filteredDocuments.length" :page="page" :size="size" @change="page = $event" />
        </template>
      </section>
    </template>
  </div>
</template>

<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { getAdminDocumentChunks, getAdminDocuments } from '../../api'
import AdminPagination from './AdminPagination.vue'

const route = useRoute()

const loading = ref(true)
const error = ref('')
const documents = ref([])
const draft = ref('')
const keyword = ref('')
const source = ref('')
const page = ref(1)
const size = 15
let chunkRequest = 0

const chunkLoading = ref(false)
const chunkError = ref('')
const chunkData = ref(null)

const selectedId = computed(() =>
  typeof route.query.doc === 'string' ? route.query.doc : ''
)

const sources = computed(() => [...new Set(documents.value.map((doc) => doc.sourceId).filter(Boolean))])
const filteredDocuments = computed(() => {
  const key = keyword.value.toLowerCase()
  return documents.value.filter((doc) =>
    (!source.value || source.value === doc.sourceId) &&
    `${doc.title || ''} ${doc.sourceId || ''}`.toLowerCase().includes(key)
  )
})
const visibleDocuments = computed(() => filteredDocuments.value.slice((page.value - 1) * size, page.value * size))

function formatPublishedDate(value) {
  if (!value) return '—'
  return value.match(/^(\d{4}-\d{2}-\d{2})T/)?.[1] || value
}

function kindTone(kind) {
  return { HEADING: 'purple', TABLE: 'amber', PARAGRAPH: '' }[kind] || 'slate'
}

function search() {
  keyword.value = draft.value
  page.value = 1
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    const result = await getAdminDocuments()
    documents.value = result.documents || []
    if (source.value && !sources.value.includes(source.value)) source.value = ''
    page.value = Math.min(page.value, Math.max(1, Math.ceil(filteredDocuments.value.length / size)))
  } catch (err) {
    error.value = err?.response?.data?.message || '知识库文档加载失败'
  } finally {
    loading.value = false
  }
}

async function loadChunks(versionId) {
  const current = ++chunkRequest
  chunkLoading.value = true
  chunkError.value = ''
  chunkData.value = null
  try {
    const result = await getAdminDocumentChunks(versionId)
    if (current === chunkRequest) chunkData.value = result
  } catch (err) {
    if (current === chunkRequest) chunkError.value = err?.response?.data?.message || '文档片段加载失败'
  } finally {
    if (current === chunkRequest) chunkLoading.value = false
  }
}

watch(
  selectedId,
  (value) => {
    if (value) loadChunks(value)
    else {
      chunkRequest += 1
      chunkLoading.value = false
      chunkData.value = null
      chunkError.value = ''
    }
  },
  { immediate: true }
)

onMounted(() => {
  if (!documents.value.length) load()
})
</script>
