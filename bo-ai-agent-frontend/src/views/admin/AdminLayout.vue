<template>
  <div class="ad-root">
    <div v-if="loading" class="ad-gate">
      <div class="ad-gate-card">
        <img src="/logo.svg" alt="" />
        <h1>正在校验管理员身份…</h1>
        <p>管理后台仅对管理员开放</p>
      </div>
    </div>

    <div v-else-if="state === 'unauth'" class="ad-gate">
      <div class="ad-gate-card">
        <img src="/logo.svg" alt="" />
        <h1>请先登录管理员账号</h1>
        <p>管理后台仅对管理员开放。请回到首页登录管理员账号后再访问。</p>
        <RouterLink to="/" class="ad-btn primary">返回首页登录</RouterLink>
      </div>
    </div>

    <div v-else-if="state === 'forbidden'" class="ad-gate">
      <div class="ad-gate-card">
        <img src="/logo.svg" alt="" />
        <h1>需要管理员权限</h1>
        <p>当前账号 {{ user?.username }} 不是管理员，无法访问管理后台。</p>
        <RouterLink to="/" class="ad-btn primary">返回对话</RouterLink>
      </div>
    </div>

    <div v-else-if="state === 'error'" class="ad-gate">
      <div class="ad-gate-card">
        <img src="/logo.svg" alt="" />
        <h1>管理后台加载失败</h1>
        <p>{{ error || '请稍后重试' }}</p>
        <button type="button" class="ad-btn primary" @click="load">重试</button>
      </div>
    </div>

    <div v-else class="ad-shell" :class="{ 'ad-shell--collapsed': !sidebarExpanded }">
      <header class="ad-topbar">
        <div class="ad-top-start">
          <RouterLink to="/admin/dashboard" class="ad-brand" aria-label="政策通管理后台">
            <img class="ad-brand-logo" src="/logo.svg" alt="" />
            <strong>政策通<span>管理后台</span></strong>
          </RouterLink>
          <button
            type="button"
            class="ad-icon-button ad-sidebar-toggle"
            aria-controls="ad-sidebar"
            :aria-expanded="sidebarExpanded"
            :aria-label="sidebarExpanded ? '收起侧边栏' : '展开侧边栏'"
            :title="sidebarExpanded ? '收起侧边栏' : '展开侧边栏'"
            @click="sidebarExpanded = !sidebarExpanded"
          >
            <AdminIcon name="menu" />
          </button>
        </div>

        <div class="ad-top-actions">
          <button type="button" class="ad-icon-button" aria-label="刷新当前页" title="刷新当前页" @click="refresh">
            <AdminIcon name="updates" />
          </button>
          <RouterLink to="/" class="ad-top-chat">
            <AdminIcon name="chat" />
            <span>返回对话</span>
          </RouterLink>
          <div class="ad-userchip" :title="user?.displayName || user?.username">
            <img :src="avatarUrl" alt="" @error="onAvatarError" />
            <strong>{{ user?.displayName || user?.username }}</strong>
          </div>
        </div>
      </header>

      <aside id="ad-sidebar" class="ad-sidebar">
        <nav class="ad-nav" aria-label="管理后台导航">
          <p class="ad-nav-label">总览</p>
          <RouterLink to="/admin/dashboard" class="ad-nav-item" aria-label="概览" title="概览">
            <AdminIcon name="dashboard" />
            <span>概览</span>
          </RouterLink>

          <p class="ad-nav-label">数据资源</p>
          <RouterLink to="/admin/knowledge" class="ad-nav-item" aria-label="知识库" title="知识库">
            <AdminIcon name="knowledge" />
            <span>知识库</span>
          </RouterLink>
          <button
            type="button"
            class="ad-nav-item ad-nav-toggle"
            :class="{ 'ad-nav-current': route.meta.resourceGroup }"
            :aria-expanded="resourcesOpen"
            aria-controls="ad-resource-navigation"
            aria-label="采集与资源"
            title="采集与资源"
            @click="resourcesOpen = !resourcesOpen"
          >
            <AdminIcon name="collect" />
            <span>采集与资源</span>
            <AdminIcon name="chevron" class="ad-nav-chevron" />
          </button>
          <div id="ad-resource-navigation" v-show="resourcesOpen" class="ad-nav-children">
            <RouterLink
              to="/admin/resources"
              class="ad-nav-item ad-nav-child"
              :class="{ 'ad-nav-current': ['AdminSourceSite', 'AdminSourceBatch'].includes(route.name) }"
              aria-label="数据源管理"
              title="数据源管理"
            >
              <AdminIcon name="sources" />
              <span>数据源管理</span>
            </RouterLink>
            <RouterLink to="/admin/resources/snapshots" class="ad-nav-item ad-nav-child" aria-label="入库快照" title="入库快照">
              <AdminIcon name="snapshot" />
              <span>入库快照</span>
            </RouterLink>
          </div>
          <RouterLink to="/admin/updates" class="ad-nav-item" aria-label="政策更新" title="政策更新">
            <AdminIcon name="updates" />
            <span>政策更新</span>
          </RouterLink>
          <RouterLink to="/admin/storage" class="ad-nav-item" aria-label="对象存储" title="对象存储">
            <AdminIcon name="storage" />
            <span>对象存储</span>
          </RouterLink>

          <p class="ad-nav-label">运营</p>
          <RouterLink to="/admin/users" class="ad-nav-item" aria-label="用户与审计" title="用户与审计">
            <AdminIcon name="users" />
            <span>用户与审计</span>
          </RouterLink>
          <RouterLink to="/admin/runs" class="ad-nav-item" aria-label="运行与模型" title="运行与模型">
            <AdminIcon name="runs" />
            <span>运行与模型</span>
          </RouterLink>
        </nav>
      </aside>

      <main class="ad-main" id="admin-main">
        <div class="ad-content">
          <nav v-if="route.name !== 'AdminDashboard'" class="ad-crumb" aria-label="当前位置">
            <RouterLink to="/admin/dashboard">概览</RouterLink>
            <span aria-hidden="true">/</span>
            <template v-if="route.meta.resourceGroup && route.name !== 'AdminSources'">
              <RouterLink to="/admin/resources">采集与资源</RouterLink>
              <span aria-hidden="true">/</span>
            </template>
            <span aria-current="page">{{ route.meta.adminTitle || '管理后台' }}</span>
          </nav>
          <RouterView :key="refreshKey" />
        </div>
      </main>
    </div>
  </div>
</template>

<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { getCurrentUser, apiUrl } from '../../api'
import AdminIcon from './AdminIcon.vue'
import './admin.css'

const route = useRoute()
const loading = ref(true)
const state = ref('ok')
const error = ref('')
const user = ref(null)
const refreshKey = ref(0)
const sidebarExpanded = ref(true)
const resourcesOpen = ref(Boolean(route.meta.resourceGroup))

watch(() => route.path, () => {
  if (route.meta.resourceGroup) resourcesOpen.value = true
})

const avatarUrl = computed(() =>
  user.value?.avatarUrl ? apiUrl(user.value.avatarUrl) : '/logo.svg'
)

function onAvatarError(event) {
  if (event?.target) event.target.src = '/logo.svg'
}

function refresh() {
  refreshKey.value += 1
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
  } catch (err) {
    state.value = 'error'
    error.value = err?.response?.data?.message || '无法连接后端服务'
  } finally {
    loading.value = false
  }
}

onMounted(load)
</script>
