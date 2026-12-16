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

    <div v-else class="ad-shell">
      <aside class="ad-sidebar">
        <RouterLink to="/admin/dashboard" class="ad-brand">
          <img class="ad-brand-logo" src="/logo.svg" alt="政策通" />
          <div>
            <strong>政策通</strong>
            <small>管理后台 · Admin Console</small>
          </div>
        </RouterLink>

        <nav class="ad-nav" aria-label="管理后台导航">
          <p class="ad-nav-label">总览</p>
          <RouterLink to="/admin/dashboard" class="ad-nav-item">
            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
              <rect x="3" y="3" width="7" height="9" rx="1.5" />
              <rect x="14" y="3" width="7" height="5" rx="1.5" />
              <rect x="14" y="12" width="7" height="9" rx="1.5" />
              <rect x="3" y="16" width="7" height="5" rx="1.5" />
            </svg>
            <span>概览</span>
          </RouterLink>

          <p class="ad-nav-label">数据资源</p>
          <RouterLink to="/admin/knowledge" class="ad-nav-item">
            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
              <path d="M4 5.5A2.5 2.5 0 0 1 6.5 3H20v15H6.5A2.5 2.5 0 0 0 4 20.5z" />
              <path d="M4 20.5A2.5 2.5 0 0 1 6.5 18H20v3H6.5" />
              <path d="M9 8h6M9 12h4" />
            </svg>
            <span>知识库</span>
          </RouterLink>
          <RouterLink to="/admin/resources" class="ad-nav-item">
            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
              <path d="M12 3v12m0 0 4-4m-4 4-4-4" />
              <path d="M4 17v2a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-2" />
            </svg>
            <span>采集与资源</span>
          </RouterLink>
          <RouterLink to="/admin/updates" class="ad-nav-item">
            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
              <path d="M20 11a8 8 0 0 0-14.9-3M4 4v4h4" />
              <path d="M4 13a8 8 0 0 0 14.9 3M20 20v-4h-4" />
            </svg>
            <span>政策更新</span>
          </RouterLink>
          <RouterLink to="/admin/storage" class="ad-nav-item">
            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
              <ellipse cx="12" cy="5" rx="8" ry="3" />
              <path d="M4 5v6c0 1.7 3.6 3 8 3s8-1.3 8-3V5" />
              <path d="M4 11v6c0 1.7 3.6 3 8 3s8-1.3 8-3v-6" />
            </svg>
            <span>对象存储</span>
          </RouterLink>

          <p class="ad-nav-label">运营</p>
          <RouterLink to="/admin/users" class="ad-nav-item">
            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
              <circle cx="9" cy="8" r="3.5" />
              <path d="M2.5 20a6.5 6.5 0 0 1 13 0" />
              <path d="M16 5.5a3.5 3.5 0 0 1 0 6.8M17.5 14.2A6.5 6.5 0 0 1 21.5 20" />
            </svg>
            <span>用户与审计</span>
          </RouterLink>
          <RouterLink to="/admin/runs" class="ad-nav-item">
            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
              <path d="M3 12h4l2.5-6 5 12 2.5-6h4" />
            </svg>
            <span>运行与模型</span>
          </RouterLink>
        </nav>

        <div class="ad-sidebar-foot">
          <span>只读管理视图</span>
          <small>仅管理员可见 · 不提供写操作</small>
        </div>
      </aside>

      <div class="ad-main">
        <header class="ad-topbar">
          <div class="ad-crumb">
            <span>首页</span>
            <i>/</i>
            <strong>{{ route.meta.adminTitle || '管理后台' }}</strong>
          </div>
          <div class="ad-top-actions">
            <button type="button" class="ad-btn" @click="refresh">刷新</button>
            <RouterLink to="/" class="ad-btn">返回对话</RouterLink>
            <div class="ad-userchip">
              <img :src="avatarUrl" alt="头像" @error="onAvatarError" />
              <div>
                <strong>{{ user?.displayName || user?.username }}</strong>
                <small>管理员</small>
              </div>
            </div>
          </div>
        </header>

        <main class="ad-content">
          <RouterView :key="refreshKey" />
        </main>
      </div>
    </div>
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import { getCurrentUser, apiUrl } from '../../api'
import './admin.css'

const route = useRoute()
const loading = ref(true)
const state = ref('ok')
const error = ref('')
const user = ref(null)
const refreshKey = ref(0)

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
