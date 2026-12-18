<template>
  <div>
    <div class="art-card p-5 mb-5">
      <div class="flex items-center justify-between mb-4">
        <h3 class="text-base font-semibold text-g-900 m-0">注册用户（{{ users.length }}）</h3>
        <ElButton :loading="loading" @click="load">刷新</ElButton>
      </div>
      <ElTable :data="users" v-loading="loading" stripe style="width: 100%">
        <ElTableColumn prop="username" label="用户名" min-width="140" />
        <ElTableColumn label="显示名称" min-width="130"><template #default="{ row }">{{ row.displayName || '—' }}</template></ElTableColumn>
        <ElTableColumn label="角色" width="100">
          <template #default="{ row }"><ElTag size="small" :type="row.role === 'ADMIN' ? 'danger' : 'info'">{{ row.role === 'ADMIN' ? '管理员' : '普通用户' }}</ElTag></template>
        </ElTableColumn>
        <ElTableColumn label="会话" width="90"><template #default="{ row }">{{ row.conversations ?? 0 }}</template></ElTableColumn>
        <ElTableColumn label="消息" width="90"><template #default="{ row }">{{ row.messages ?? 0 }}</template></ElTableColumn>
        <ElTableColumn label="收藏 / 反馈" width="110"><template #default="{ row }">{{ row.favorites ?? 0 }} / {{ row.feedback ?? 0 }}</template></ElTableColumn>
        <ElTableColumn label="注册时间" min-width="170"><template #default="{ row }">{{ formatTime(row.createdAt) }}</template></ElTableColumn>
      </ElTable>
    </div>
    <div class="art-card p-5">
      <h3 class="text-base font-semibold text-g-900 mb-4 mt-0">认证审计事件（最近 {{ events.length }} 条）</h3>
      <ElTable :data="events" v-loading="loading" stripe style="width: 100%">
        <ElTableColumn label="时间" min-width="170"><template #default="{ row }">{{ formatTime(row.createdAt) }}</template></ElTableColumn>
        <ElTableColumn prop="eventType" label="事件" min-width="150" />
        <ElTableColumn prop="username" label="账号" min-width="120" />
        <ElTableColumn prop="ip" label="IP" min-width="130" />
        <ElTableColumn prop="detail" label="详情" min-width="200" show-overflow-tooltip />
      </ElTable>
    </div>
  </div>
</template>

<script setup lang="ts">
  import { ElMessage } from 'element-plus'
  import { fetchAdminAuthEvents, fetchAdminUsers } from '@/api/policy'
  defineOptions({ name: 'PolicyUsers' })
  const users = ref<any[]>([])
  const events = ref<any[]>([])
  const loading = ref(false)
  const formatTime = (v: any) => {
    if (!v) return '—'
    const d = new Date(v)
    return Number.isNaN(d.getTime()) ? String(v) : d.toLocaleString('zh-CN')
  }
  const load = async () => {
    loading.value = true
    try {
      const [u, e] = await Promise.all([fetchAdminUsers(), fetchAdminAuthEvents(100)])
      users.value = u?.users || []
      events.value = e?.events || []
    } catch (err: any) { ElMessage.error(err?.message || '加载用户与审计失败') } finally { loading.value = false }
  }
  onMounted(load)
</script>
