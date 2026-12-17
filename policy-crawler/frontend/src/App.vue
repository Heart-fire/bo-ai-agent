<template>
  <div class="app-shell">
    <aside class="app-sidebar">
      <div class="brand">
        <div class="brand-logo">
          <svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round">
            <path d="M4 6.5 12 3l8 3.5v11L12 21l-8-3.5z" />
            <path d="M12 3v18M4 6.5l8 3.5 8-3.5" />
          </svg>
        </div>
        <div>
          <div class="brand-name">政策采集管理</div>
          <div class="brand-sub">POLICY CRAWLER</div>
        </div>
      </div>

      <nav class="app-menu">
        <div class="menu-label">采集管理</div>
        <router-link class="menu-item" :class="{ active: isSitesActive }" to="/sites">
          <span>站点列表</span>
        </router-link>
        <router-link class="menu-item" :class="{ active: isScheduleActive }" to="/schedule">
          <span>调度管理</span>
        </router-link>
      </nav>

      <div class="sidebar-foot">
        <div class="foot-title">政策抓取服务</div>
        <div class="foot-desc">独立抓取库 · policy_crawl</div>
      </div>
    </aside>

    <div class="app-main">
      <header class="app-header">
        <el-breadcrumb separator="/">
          <el-breadcrumb-item :to="{ path: '/sites' }">采集管理</el-breadcrumb-item>
          <el-breadcrumb-item v-for="(item, idx) in crumbs" :key="idx" :to="item.to">
            {{ item.title }}
          </el-breadcrumb-item>
        </el-breadcrumb>
        <div class="header-actions">
          <el-button text @click="reloadKey++">刷新</el-button>
        </div>
      </header>

      <main class="app-content">
        <router-view v-slot="{ Component }">
          <component :is="Component" :key="route.fullPath + ':' + reloadKey" />
        </router-view>
      </main>
    </div>
  </div>
</template>

<script setup>
import { computed, ref } from 'vue'
import { useRoute } from 'vue-router'

const route = useRoute()
const reloadKey = ref(0)

const isSitesActive = computed(() => route.path.startsWith('/sites'))
const isScheduleActive = computed(() => route.path.startsWith('/schedule'))

const crumbs = computed(() => {
  if (route.name === 'schedule') return [{ title: '调度管理' }]
  if (route.name === 'site-detail') return [{ title: '站点详情' }]
  if (route.name === 'batch-detail') {
    return [
      { title: '站点详情', to: { name: 'site-detail', params: { siteCode: route.params.siteCode } } },
      { title: '抓取批次' }
    ]
  }
  return [{ title: '站点列表' }]
})
</script>
