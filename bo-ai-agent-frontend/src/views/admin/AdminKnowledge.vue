<template>
  <div>
    <template v-if="selectedId">
      <button type="button" class="ad-back" @click="closeDetail">← 返回文档列表</button>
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
          <p>已发布索引文档，可下钻查看归一化片段与引用来源</p>
        </div>
        <div class="ad-page-actions">
          <div class="ad-toolbar">
            <input
              v-model.trim="keyword"
              class="ad-input"
              type="search"
              placeholder="搜索文档标题 / 来源"
            />
          </div>
        </div>
      </div>

      <section v-if="loading" class="ad-state">
        <h2>正在加载知识库文档…</h2>
      </section>
      <section v-else-if="error" class="ad-state">
        <h2>加载失败</h2>
        <p>{{ error }}</p>
        <button type="button" class="ad-btn primary" @click="load">重试</button>
      </section>

      <template v-else>
        <div class="ad-table-wrap">
          <table class="ad-table">
            <thead>
              <tr>
                <th>文档标题</th>
                <th>来源</th>
                <th class="num">片段</th>
                <th>状态</th>
                <th>网页标注发布日期</th>
                <th>官方链接</th>
                <th class="actions">操作</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="doc in filteredDocuments" :key="doc.versionId">
                <td>{{ doc.title }}</td>
                <td><code>{{ doc.sourceId }}</code></td>
                <td class="num">{{ doc.chunks }}</td>
                <td><span class="ad-badge green">{{ doc.status }}</span></td>
                <td>{{ doc.publishedAt || '未知' }}</td>
                <td>
                  <a
                    v-if="doc.url"
                    :href="doc.url"
                    target="_blank"
                    rel="noopener noreferrer"
                    >官网 ↗</a
                  >
                  <span v-else>—</span>
                </td>
                <td class="actions">
                  <button
                    type="button"
                    class="ad-inline-link"
                    @click="openDetail(doc.versionId)"
                  >
                    查看片段
                  </button>
                </td>
              </tr>
              <tr v-if="!filteredDocuments.length">
                <td colspan="7" class="ad-empty">
                  {{ keyword ? '没有匹配的文档' : '暂无已发布文档' }}
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </template>
    </template>
  </div>
</template>

<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { getAdminDocumentChunks, getAdminOverview } from '../../api'

const route = useRoute()
const router = useRouter()

const loading = ref(true)
const error = ref('')
const documents = ref([])
const keyword = ref('')

const chunkLoading = ref(false)
const chunkError = ref('')
const chunkData = ref(null)

const selectedId = computed(() =>
  typeof route.query.doc === 'string' ? route.query.doc : ''
)

const filteredDocuments = computed(() => {
  const key = keyword.value.toLowerCase()
  if (!key) return documents.value
  return documents.value.filter(
    (doc) =>
      String(doc.title || '').toLowerCase().includes(key) ||
      String(doc.sourceId || '').toLowerCase().includes(key)
  )
})

function kindTone(kind) {
  return { HEADING: 'purple', TABLE: 'amber', PARAGRAPH: '' }[kind] || 'slate'
}

function openDetail(versionId) {
  router.push({ path: route.path, query: { doc: versionId } })
}

function closeDetail() {
  router.push({ path: route.path })
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    const overview = await getAdminOverview()
    documents.value = overview.documents || []
  } catch (err) {
    error.value = err?.response?.data?.message || '知识库文档加载失败'
  } finally {
    loading.value = false
  }
}

async function loadChunks(versionId) {
  if (!versionId) return
  chunkLoading.value = true
  chunkError.value = ''
  chunkData.value = null
  try {
    chunkData.value = await getAdminDocumentChunks(versionId)
  } catch (err) {
    chunkError.value = err?.response?.data?.message || '文档片段加载失败'
  } finally {
    chunkLoading.value = false
  }
}

watch(
  selectedId,
  (value) => {
    if (value) loadChunks(value)
    else {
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
