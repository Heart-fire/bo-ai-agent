<template>
  <div class="doc-page">
    <header class="site-header">
      <div class="header-inner">
        <router-link to="/" class="brand">
          <img class="brand-logo" src="/logo.svg" alt="政策通" />
          <span class="brand-name">政策通</span>
        </router-link>
        <nav class="site-nav">
          <router-link to="/docs" class="nav-link active">文档</router-link>
          <router-link to="/about" class="nav-link">关于</router-link>
          <button class="nav-start-btn" @click="$router.push('/')">
            立即开始
          </button>
        </nav>
      </div>
    </header>

    <main class="doc-main">
      <div class="doc-container">
        <aside class="doc-sidebar">
          <div class="sidebar-sticky">
            <h3 class="sidebar-title">目录</h3>
            <ul class="sidebar-nav">
              <li v-for="section in sections" :key="section.id">
                <a
                  :href="'#' + section.id"
                  class="sidebar-link"
                  :class="{ active: activeSection === section.id }"
                  @click.prevent="scrollTo(section.id)"
                  >{{ section.title }}</a
                >
              </li>
            </ul>
          </div>
        </aside>

        <div class="doc-content">
          <section :id="sections[0].id" class="doc-section">
            <h2 class="section-title">{{ sections[0].title }}</h2>
            <p class="section-desc">
              打开首页即可直接提问。游客无需登录，登录账号后可使用深度分析。
              当前资料库已收录海淀区灵活就业社会保险补贴的政策和解读，回答附原文引用与官网链接。
            </p>
            <div class="feature-grid">
              <div class="feature-card">
                <div class="feature-icon">
                  <svg
                    width="22"
                    height="22"
                    viewBox="0 0 24 24"
                    fill="none"
                    stroke="currentColor"
                    stroke-width="2"
                  >
                    <path d="M21 15a2 2 0 0 1-2 2H7l-4 4V5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2z" />
                  </svg>
                </div>
                <h3>政策问答</h3>
                <p>
                  基于已入库政策资料检索并生成回答，支持多轮追问。适合查询申请材料、条件、办理地点和政策变化。
                </p>
                <button class="feature-btn" @click="$router.push('/')">
                  开始提问
                </button>
              </div>
              <div class="feature-card">
                <div class="feature-icon">
                  <svg
                    width="22"
                    height="22"
                    viewBox="0 0 24 24"
                    fill="none"
                    stroke="currentColor"
                    stroke-width="2"
                  >
                    <circle cx="11" cy="11" r="8" />
                    <line x1="21" y1="21" x2="16.65" y2="16.65" />
                  </svg>
                </div>
                <h3>深度分析</h3>
                <p>
                  登录后切换到深度思考模式，系统按证据缺口在知识库内补查，适合核对多个政策来源。
                </p>
                <button class="feature-btn" @click="$router.push('/')">
                  去体验（需登录）
                </button>
              </div>
            </div>
          </section>

          <section :id="sections[1].id" class="doc-section">
            <h2 class="section-title">{{ sections[1].title }}</h2>
            <div class="steps">
              <div class="step">
                <div class="step-number">1</div>
                <div class="step-body">
                  <h3>输入问题</h3>
                  <p>
                    在首页输入框中描述事项、地区和个人情况，也可以直接点击下方推荐问题。回答会先给结论，再针对影响结论的缺失条件追问。
                  </p>
                </div>
              </div>
              <div class="step">
                <div class="step-number">2</div>
                <div class="step-body">
                  <h3>选择回答模式</h3>
                  <p>
                    <strong>政策问答</strong> — 游客即可使用，基于已入库资料检索回答。<br />
                    <strong>深度思考</strong> — 登录后按证据缺口补查库内政策，合并原文证据后生成分析。
                  </p>
                </div>
              </div>
              <div class="step">
                <div class="step-number">3</div>
                <div class="step-body">
                  <h3>查看原文依据</h3>
                  <p>
                    点击回答中的引用编号可打开右侧“引用原文”面板，系统会定位到对应政策原文并高亮被引用的段落；面板顶部可查看文号、发文机关、发布日期和时效标注，并可点击“官方原文”前往官网核对。
                  </p>
                </div>
              </div>
              <div class="step">
                <div class="step-number">4</div>
                <div class="step-body">
                  <h3>游客与账号</h3>
                  <p>
                    游客可以直接提问、追问、复制回答和查看引用，临时对话只保存在当前页面，刷新后清空。
                    点击右上角“登录”可注册或登录账号；登录后可使用深度分析，退出后回到游客状态。收藏、反馈、政策匹配、账号历史和跨设备同步暂未开放。
                  </p>
                </div>
              </div>
            </div>
          </section>

          <section :id="sections[2].id" class="doc-section">
            <h2 class="section-title">{{ sections[2].title }}</h2>
            <div class="coverage-list">
              <div class="coverage-card">
                <span class="coverage-tag">已入库</span>
                <div>
                  <h4>海淀区灵活就业社会保险补贴</h4>
                  <p>
                    政策正文与政策解读已解析并发布到向量库，支持检索、带引用回答和原文查看。具体以官方最新规定为准。
                  </p>
                </div>
              </div>
              <div class="coverage-card">
                <span class="coverage-tag muted">未完成</span>
                <div>
                  <h4>附件与图解</h4>
                  <p>
                    相关 PDF 附件和图解尚未解析入库，暂不能据此回答细节；完整解析与持久任务仍在建设中。
                  </p>
                </div>
              </div>
              <div class="coverage-card">
                <span class="coverage-tag muted">计划中</span>
                <div>
                  <h4>其他政策领域</h4>
                  <p>
                    社保公积金、交通出行、住房安居、积分落户、创业就业、税收优惠、教育就学、医疗健康等方向按需逐步补充，暂不承诺全面覆盖。
                  </p>
                </div>
              </div>
            </div>
          </section>

          <section :id="sections[3].id" class="doc-section">
            <h2 class="section-title">{{ sections[3].title }}</h2>
            <div class="faq-list">
              <div v-for="(faq, i) in faqs" :key="i" class="faq-item">
                <button class="faq-question" @click="toggleFaq(i)">
                  <span>{{ faq.q }}</span>
                  <svg
                    width="16"
                    height="16"
                    viewBox="0 0 24 24"
                    fill="none"
                    stroke="currentColor"
                    stroke-width="2"
                    :style="{
                      transform: openFaqs.includes(i) ? 'rotate(180deg)' : ''
                    }"
                    class="faq-arrow"
                  >
                    <polyline points="6 9 12 15 18 9" />
                  </svg>
                </button>
                <div class="faq-answer" v-show="openFaqs.includes(i)">
                  <p>{{ faq.a }}</p>
                </div>
              </div>
            </div>
          </section>
        </div>
      </div>
    </main>

    <footer class="site-footer">
      © 2026 政策通 · AI 政策咨询平台 · 仅供参考，具体以官方文件为准
    </footer>
  </div>
</template>

<script setup>
import { ref } from 'vue'
import { useHead } from '@vueuse/head'

useHead({
  title: '文档 - 政策通',
  meta: [
    {
      name: 'description',
      content: '政策通使用文档：快速开始、使用指南、资料覆盖和常见问题'
    }
  ]
})

const sections = [
  { id: 'quick-start', title: '快速开始' },
  { id: 'guide', title: '使用指南' },
  { id: 'domains', title: '资料覆盖' },
  { id: 'faq', title: '常见问题' }
]

const faqs = [
  {
    q: '政策通提供的信息准确吗？',
    a: '政策通基于已入库的官方政策资料检索并生成回答，正文中的引用编号可以打开原文摘录和官方链接核对。政策可能更新，办理前请以官方最新文件为准。'
  },
  {
    q: '游客和登录用户有什么区别？',
    a: '游客可以直接使用政策问答，临时对话保存在当前页面内存中，刷新后清空。登录后可使用深度分析模式；退出登录后仍可作为游客使用。收藏、反馈、政策匹配、账号历史及跨设备同步暂未开放。'
  },
  {
    q: '深度分析和政策问答有什么区别？',
    a: '政策问答基于已入库的政策资料检索并直接回答，适合查询材料、条件、地点和流程。深度思考需要登录，可针对证据缺口在知识库内继续查证，适合核对多个政策来源。'
  },
  {
    q: '当前有哪些可用资料？',
    a: '目前已收录海淀区灵活就业社会保险补贴的政策和解读，政策问答已可基于这些内容回答并给出原文引用。相关 PDF 附件与图解尚未解析入库，其他政策领域仍在逐步补充。'
  },
  {
    q: '引用编号怎么查看原文？',
    a: '点击回答中的引用编号会打开右侧“引用原文”面板，定位并高亮被引用的原文段落，同时显示文号、发文机关、发布日期和时效标注；点击“官方原文”可打开官网核对完整内容。若回答引用了多份资料，可在面板顶部切换引用编号查看。'
  },
  {
    q: '对话内容会保留吗？',
    a: '游客对话仅在服务端短期保留用于上下文追问，不写入账号历史；临时会话在页面刷新后清空。登录账号的会话保存在当前会话中（7 天有效）。模型调用会使用外部服务，请勿填写不必要的身份证号等敏感信息。'
  }
]

const activeSection = ref('quick-start')
const openFaqs = ref([])

const scrollTo = (id) => {
  activeSection.value = id
  document.getElementById(id)?.scrollIntoView({
    behavior: 'smooth',
    block: 'start'
  })
}

const toggleFaq = (i) => {
  const idx = openFaqs.value.indexOf(i)
  if (idx >= 0) openFaqs.value.splice(idx, 1)
  else openFaqs.value.push(i)
}
</script>

<style scoped>
.doc-page {
  min-height: 100vh;
  background: #fff;
  display: flex;
  flex-direction: column;
  color: #1e293b;
}

.site-header {
  position: sticky;
  top: 0;
  z-index: 50;
  background: rgba(255, 255, 255, 0.92);
  backdrop-filter: blur(12px);
  border-bottom: 1px solid #e5e9f1;
}
.header-inner {
  max-width: 1100px;
  margin: 0 auto;
  padding: 14px 24px;
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.brand {
  display: flex;
  align-items: center;
  gap: 10px;
  text-decoration: none;
}
.brand-logo {
  width: 32px;
  height: 32px;
  border-radius: 8px;
  object-fit: cover;
  display: block;
}
.brand-name {
  font-size: 16px;
  font-weight: 600;
  color: #1e293b;
}
.site-nav {
  display: flex;
  align-items: center;
  gap: 24px;
}
.nav-link {
  font-size: 14px;
  color: #64748b;
  text-decoration: none;
  transition: color 0.15s;
}
.nav-link:hover,
.nav-link.active {
  color: #2563eb;
  font-weight: 500;
}
.nav-start-btn {
  padding: 7px 16px;
  border-radius: 9px;
  background: #2563eb;
  border: 1px solid #2563eb;
  color: #fff;
  font-size: 13px;
  font-weight: 500;
  cursor: pointer;
  transition: background 0.15s ease;
}
.nav-start-btn:hover {
  background: #1d4ed8;
  border-color: #1d4ed8;
}

.doc-main {
  flex: 1;
  max-width: 1100px;
  width: 100%;
  margin: 0 auto;
  padding: 40px 24px;
}
.doc-container {
  display: flex;
  gap: 48px;
}

.doc-sidebar {
  width: 200px;
  flex-shrink: 0;
}
.sidebar-sticky {
  position: sticky;
  top: 80px;
}
.sidebar-title {
  font-size: 12px;
  font-weight: 600;
  color: #94a3b8;
  letter-spacing: 0.05em;
  margin: 0 0 16px;
}
.sidebar-nav {
  list-style: none;
  padding: 0;
  margin: 0;
  display: flex;
  flex-direction: column;
  gap: 4px;
}
.sidebar-link {
  display: block;
  padding: 8px 12px;
  border-radius: 8px;
  font-size: 14px;
  color: #64748b;
  text-decoration: none;
  transition: all 0.15s;
}
.sidebar-link:hover {
  color: #1e293b;
  background: #f8f9fc;
}
.sidebar-link.active {
  color: #2563eb;
  background: #eaf1ff;
  font-weight: 500;
}

.doc-content {
  flex: 1;
  min-width: 0;
}
.doc-section {
  margin-bottom: 56px;
  scroll-margin-top: 80px;
}
.section-title {
  font-size: 1.4rem;
  font-weight: 700;
  margin: 0 0 16px;
  color: #1e293b;
}
.section-desc {
  font-size: 0.92rem;
  color: #64748b;
  line-height: 1.8;
  margin: 0 0 24px;
}

.feature-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 16px;
}
.feature-card {
  padding: 24px;
  border-radius: 14px;
  border: 1px solid #e5e9f1;
  background: #fff;
  transition: border-color 0.2s;
}
.feature-card:hover {
  border-color: #93b4f5;
}
.feature-card h3 {
  font-size: 1rem;
  font-weight: 600;
  margin: 12px 0 8px;
  color: #1e293b;
}
.feature-card p {
  font-size: 0.85rem;
  color: #64748b;
  line-height: 1.7;
  margin: 0 0 16px;
}
.feature-icon {
  width: 40px;
  height: 40px;
  border-radius: 10px;
  display: flex;
  align-items: center;
  justify-content: center;
  background: #eaf1ff;
  color: #2563eb;
}
.feature-btn {
  padding: 7px 14px;
  border-radius: 8px;
  border: 1px solid #dbe2ea;
  background: #fff;
  font-size: 13px;
  font-weight: 500;
  color: #2563eb;
  cursor: pointer;
  transition: all 0.15s;
}
.feature-btn:hover {
  background: #eaf1ff;
  border-color: #93b4f5;
}

.steps {
  display: flex;
  flex-direction: column;
  gap: 0;
}
.step {
  display: flex;
  gap: 18px;
  padding: 20px 0;
  border-bottom: 1px solid #e5e9f1;
}
.step:last-child {
  border-bottom: none;
}
.step-number {
  width: 32px;
  height: 32px;
  border-radius: 9px;
  background: #eaf1ff;
  color: #2563eb;
  display: flex;
  align-items: center;
  justify-content: center;
  font-weight: 600;
  font-size: 14px;
  flex-shrink: 0;
}
.step-body h3 {
  font-size: 0.95rem;
  font-weight: 600;
  margin: 4px 0 6px;
  color: #1e293b;
}
.step-body p {
  font-size: 0.88rem;
  color: #64748b;
  line-height: 1.8;
  margin: 0;
}
.step-body strong {
  color: #334155;
  font-weight: 600;
}

.coverage-list {
  display: grid;
  gap: 12px;
}
.coverage-card {
  display: flex;
  gap: 14px;
  padding: 18px 20px;
  border-radius: 12px;
  background: #fff;
  border: 1px solid #e5e9f1;
  align-items: flex-start;
}
.coverage-tag {
  flex-shrink: 0;
  padding: 3px 9px;
  border-radius: 6px;
  background: #eaf1ff;
  color: #2563eb;
  font-size: 11px;
  font-weight: 500;
  margin-top: 2px;
}
.coverage-tag.muted {
  background: #f1f5f9;
  color: #64748b;
}
.coverage-card h4 {
  font-size: 0.92rem;
  font-weight: 600;
  margin: 0 0 4px;
  color: #1e293b;
}
.coverage-card p {
  font-size: 0.84rem;
  color: #64748b;
  line-height: 1.7;
  margin: 0;
}

.faq-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.faq-item {
  border-radius: 12px;
  border: 1px solid #e5e9f1;
  background: #fff;
  overflow: hidden;
}
.faq-question {
  width: 100%;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 15px 18px;
  background: none;
  border: none;
  cursor: pointer;
  font-size: 0.9rem;
  font-weight: 500;
  color: #1e293b;
  text-align: left;
  font-family: inherit;
}
.faq-question:hover {
  background: #f8f9fc;
  border-color: transparent;
}
.faq-arrow {
  transition: transform 0.2s;
  flex-shrink: 0;
  color: #94a3b8;
}
.faq-answer {
  padding: 0 18px 16px;
}
.faq-answer p {
  font-size: 0.85rem;
  color: #64748b;
  line-height: 1.8;
  margin: 0;
}

.site-footer {
  text-align: center;
  padding: 22px 16px;
  font-size: 12px;
  color: #94a3b8;
  border-top: 1px solid #e5e9f1;
}

@media (max-width: 768px) {
  .doc-container {
    flex-direction: column;
    gap: 24px;
  }
  .doc-sidebar {
    width: 100%;
  }
  .sidebar-sticky {
    position: static;
  }
  .sidebar-nav {
    flex-direction: row;
    flex-wrap: wrap;
    gap: 4px;
  }
  .sidebar-link {
    padding: 6px 10px;
    font-size: 13px;
  }
  .feature-grid {
    grid-template-columns: 1fr;
  }
}
@media (max-width: 640px) {
  .site-nav {
    gap: 14px;
  }
  .nav-link {
    display: none;
  }
}
</style>
