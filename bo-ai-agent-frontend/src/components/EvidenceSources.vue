<template>
  <section
    v-if="items.length"
    class="evidence-sources"
    aria-label="本次回答的依据资料"
  >
    <p class="sources-heading">
      依据资料 <span>{{ items.length }} 条原文摘录</span>
    </p>
    <article
      v-for="source in items"
      :id="`${prefix}-${source.id}`"
      :key="source.id"
      class="source-card"
      tabindex="-1"
    >
      <div class="source-heading">
        <span class="source-number">{{ source.number }}</span>
        <a
          v-if="source.url"
          :href="source.url"
          target="_blank"
          rel="noopener noreferrer"
          >{{ source.title }} <span aria-hidden="true">↗</span></a
        >
        <span v-else>{{ source.title }}</span>
      </div>
      <p class="source-meta">{{ source.site }} · {{ source.label }}</p>
      <p v-if="source.publishedAt" class="source-meta">
        网页标注发布日期：{{ source.publishedAt }}
      </p>
      <blockquote v-if="source.text" class="source-excerpt">
        {{ source.text }}
      </blockquote>
      <p v-else class="source-meta">本次响应未包含原文摘录，可打开来源核对。</p>
      <details class="source-trace">
        <summary>查看追溯详情</summary>
        <dl>
          <template v-for="field in traceFields" :key="field.key">
            <template v-if="source[field.key]"
              ><dt>{{ field.label }}</dt>
              <dd>{{ source[field.key] }}</dd></template
            >
          </template>
        </dl>
      </details>
    </article>
  </section>
</template>

<script setup>
import { computed } from 'vue'
import { evidenceSources } from '../utils/evidence.js'
const props = defineProps({
  sources: { type: Array, default: () => [] },
  prefix: { type: String, required: true }
})
const items = computed(() => evidenceSources(props.sources))
const traceFields = [
  { key: 'location', label: '原件定位' },
  { key: 'chunkId', label: '片段编号' },
  { key: 'versionId', label: '内容版本' },
  { key: 'captureId', label: '采集快照' },
  { key: 'rawSha256', label: '原件校验值' }
]
</script>

<style scoped>
.evidence-sources {
  margin-top: 20px;
  font-size: 13px;
  color: #475569;
  min-width: 0;
}
.sources-heading {
  color: #334155;
  font-weight: 600;
  margin-bottom: 10px;
}
.sources-heading span {
  font-weight: 400;
  font-size: 11px;
  color: #64748b;
  margin-left: 8px;
}
.source-card {
  border: 1px solid #e2e8f0;
  border-radius: 10px;
  background: #fefbf7;
  padding: 14px;
  margin-top: 9px;
  scroll-margin-block: 20px;
  overflow-wrap: anywhere;
}
.source-card:focus {
  outline: 2px solid #d9986a;
  outline-offset: 3px;
}
.source-heading {
  display: flex;
  align-items: baseline;
  gap: 9px;
  color: #334155;
  font-weight: 600;
  line-height: 1.6;
}
.source-number {
  background: #fdf0e4;
  color: #b65b37;
  border-radius: 4px;
  padding: 0 6px;
  flex-shrink: 0;
  font-size: 11px;
}
a {
  color: #b65b37;
}
a:hover {
  text-decoration: underline;
}
a:focus-visible,
summary:focus-visible {
  outline: 2px solid #d9986a;
  outline-offset: 3px;
}
.source-meta {
  font-size: 11px;
  color: #64748b;
  margin-top: 7px;
  line-height: 1.6;
}
.source-excerpt {
  white-space: pre-wrap;
  border-left: 2px solid #e6c5aa;
  padding-left: 10px;
  margin: 10px 0;
  line-height: 1.8;
  max-height: 220px;
  overflow-y: auto;
}
.source-trace {
  border-top: 1px solid #eee2d6;
  margin-top: 10px;
  padding-top: 8px;
  font-size: 11px;
  color: #64748b;
}
summary {
  cursor: pointer;
  width: fit-content;
}
dl {
  display: grid;
  grid-template-columns: 72px minmax(0, 1fr);
  gap: 7px 8px;
  margin-top: 10px;
}
dd {
  margin: 0;
}
</style>
