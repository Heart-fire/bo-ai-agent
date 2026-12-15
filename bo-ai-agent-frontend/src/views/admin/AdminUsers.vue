<template>
  <div>
    <div class="ad-page-head">
      <div>
        <h1>用户与审计</h1>
        <p>注册账号只读视图（不含凭证）与认证审计事件</p>
      </div>
      <div class="ad-page-actions">
        <div class="ad-tabs" role="tablist">
          <button
            type="button"
            role="tab"
            :aria-selected="tab === 'users'"
            :class="{ active: tab === 'users' }"
            @click="tab = 'users'"
          >
            用户列表 {{ users.length }}
          </button>
          <button
            type="button"
            role="tab"
            :aria-selected="tab === 'events'"
            :class="{ active: tab === 'events' }"
            @click="tab = 'events'"
          >
            认证审计 {{ events.length }}
          </button>
        </div>
      </div>
    </div>

    <section v-if="loading" class="ad-state">
      <h2>正在加载用户与审计数据…</h2>
    </section>
    <section v-else-if="error" class="ad-state">
      <h2>加载失败</h2>
      <p>{{ error }}</p>
      <button type="button" class="ad-btn primary" @click="load">重试</button>
    </section>

    <template v-else>
      <div v-if="tab === 'users'" class="ad-table-wrap">
        <table class="ad-table">
          <thead>
            <tr>
              <th>用户名</th>
              <th>显示名称</th>
              <th>性别</th>
              <th>角色</th>
              <th>注册时间</th>
              <th class="num">会话</th>
              <th class="num">消息</th>
              <th class="num">收藏集</th>
              <th class="num">反馈</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="item in users" :key="item.username">
              <td><code>{{ item.username }}</code></td>
              <td>{{ item.displayName || '—' }}</td>
              <td>{{ genderLabel(item.gender) }}</td>
              <td>
                <span
                  class="ad-badge"
                  :class="item.role === 'ADMIN' ? 'purple' : 'slate'"
                  >{{ item.role === 'ADMIN' ? '管理员' : '普通用户' }}</span
                >
              </td>
              <td>{{ formatDate(item.createdAt) }}</td>
              <td class="num">{{ item.conversations }}</td>
              <td class="num">{{ item.messages }}</td>
              <td class="num">{{ item.favorites }}</td>
              <td class="num">{{ item.feedback }}</td>
            </tr>
            <tr v-if="!users.length">
              <td colspan="9" class="ad-empty">暂无注册用户</td>
            </tr>
          </tbody>
        </table>
      </div>

      <div v-else class="ad-table-wrap">
        <table class="ad-table">
          <thead>
            <tr>
              <th>时间</th>
              <th>事件类型</th>
              <th>用户名</th>
              <th>IP</th>
              <th>详情</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="(event, index) in events" :key="event.createdAt + index">
              <td>{{ formatDate(event.createdAt) }}</td>
              <td>
                <span class="ad-badge" :class="eventTone(event.eventType)">{{
                  eventLabel(event.eventType)
                }}</span>
              </td>
              <td><code>{{ event.username || '—' }}</code></td>
              <td><code>{{ event.ip || '—' }}</code></td>
              <td>{{ event.detail || '—' }}</td>
            </tr>
            <tr v-if="!events.length">
              <td colspan="5" class="ad-empty">暂无认证审计事件</td>
            </tr>
          </tbody>
        </table>
      </div>
    </template>
  </div>
</template>

<script setup>
import { onMounted, ref } from 'vue'
import { getAdminAuthEvents, getAdminUsers } from '../../api'

const loading = ref(true)
const error = ref('')
const tab = ref('users')
const users = ref([])
const events = ref([])

function genderLabel(gender) {
  return { MALE: '男', FEMALE: '女', UNKNOWN: '保密' }[gender] || '保密'
}

function eventLabel(type) {
  return (
    {
      REGISTER: '注册',
      LOGIN_SUCCESS: '登录成功',
      LOGIN_FAILED: '登录失败',
      LOGIN_BLOCKED: '登录限流',
      LOGOUT: '退出登录'
    }[type] || type
  )
}

function eventTone(type) {
  return (
    {
      REGISTER: '',
      LOGIN_SUCCESS: 'green',
      LOGIN_FAILED: 'red',
      LOGIN_BLOCKED: 'amber',
      LOGOUT: 'slate'
    }[type] || 'slate'
  )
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
    const [userData, eventData] = await Promise.all([
      getAdminUsers(),
      getAdminAuthEvents(100)
    ])
    users.value = userData.users || []
    events.value = eventData.events || []
  } catch (err) {
    error.value =
      err?.response?.data?.message || '用户与审计数据加载失败'
  } finally {
    loading.value = false
  }
}

onMounted(load)
</script>
