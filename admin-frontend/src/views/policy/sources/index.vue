<template>
  <div class="policy-sources">
    <ArtSearchBar
      v-model="filters"
      :items="searchItems"
      :default-expanded="true"
      @search="onSearch"
      @reset="onSearch"
    />

    <div class="art-card p-5">
      <div class="flex justify-end mb-3">
        <ElButton type="primary" @click="openCreateSite">新增站点</ElButton>
      </div>
      <ElTable :data="pagedSites" v-loading="loading" stripe style="width: 100%">
        <ElTableColumn label="站点名称 / 编码" min-width="200">
          <template #default="{ row }">
            <div class="font-medium text-g-900 truncate" :title="row.name">{{ row.name }}</div>
            <div class="text-xs text-g-600">{{ row.siteCode }}</div>
          </template>
        </ElTableColumn>
        <ElTableColumn label="网站类型" width="100">
          <template #default="{ row }">
            <ElTag size="small" :type="typeTag(row.siteType)">{{ row.siteType || '未分类' }}</ElTag>
          </template>
        </ElTableColumn>
        <ElTableColumn label="官网地址" min-width="230">
          <template #default="{ row }">
            <a
              class="text-theme text-xs"
              :href="row.homeUrl"
              target="_blank"
              rel="noopener noreferrer"
              :title="row.homeUrl || ''"
            >{{ row.homeUrl || '—' }}</a>
          </template>
        </ElTableColumn>
        <ElTableColumn label="数据总量" width="110">
          <template #default="{ row }">
            <span class="font-medium text-g-900">{{ formatNum(row.policyCount) }}</span>
          </template>
        </ElTableColumn>
        <ElTableColumn label="状态" width="90">
          <template #default="{ row }">
            <ElTag v-if="row.latestRunStatus === 'RUNNING' || row.latestRunStatus === 'PENDING'" size="small" type="warning">抓取中</ElTag>
            <ElTag v-else size="small" type="success">空闲</ElTag>
          </template>
        </ElTableColumn>
        <ElTableColumn label="创建时间" min-width="160">
          <template #default="{ row }">{{ formatTime(row.createdAt) }}</template>
        </ElTableColumn>
        <ElTableColumn label="最近采集时间" min-width="160">
          <template #default="{ row }">{{ formatTime(row.lastCrawledAt) }}</template>
        </ElTableColumn>
        <ElTableColumn label="操作" width="130" fixed="right">
          <template #default="{ row }">
            <ElButton type="primary" link @click="openSite(row.siteCode)">查看</ElButton>
            <ElButton type="primary" link @click="openEditSite(row)">编辑</ElButton>
          </template>
        </ElTableColumn>
      </ElTable>

      <div class="flex justify-end mt-4">
        <ElPagination
          v-model:current-page="page"
          :page-size="pageSize"
          :total="filteredSites.length"
          layout="total, prev, pager, next"
          background
        />
      </div>
    </div>

    <ElDialog v-model="siteDialogVisible" :title="siteDialogMode === 'create' ? '新增站点' : '编辑站点'" width="min(560px, 94vw)" append-to-body>
      <ArtForm
        v-model="siteForm"
        :items="siteFormItems"
        label-position="left"
        label-width="110px"
        :span="24"
        :show-reset="false"
        :show-submit="false"
      />
      <template #footer>
        <ElButton :disabled="savingSite" @click="siteDialogVisible = false">取消</ElButton>
        <ElButton type="primary" :loading="savingSite" @click="submitSite">
          {{ siteDialogMode === 'create' ? '新增' : '保存' }}
        </ElButton>
      </template>
    </ElDialog>
  </div>
</template>

<script setup lang="ts">
  import { ElMessage } from 'element-plus'
  import ArtSearchBar from '@/components/core/forms/art-search-bar/index.vue'
  import ArtForm from '@/components/core/forms/art-form/index.vue'
  import { createAdminSource, fetchAdminSources, updateAdminSource } from '@/api/policy'

  defineOptions({ name: 'PolicySources' })

  const router = useRouter()
  const pageSize = 10
  const page = ref(1)
  const sites = ref<any[]>([])
  const loading = ref(false)
  const filters = reactive<Record<string, any>>({ keyword: '', siteType: '', status: '' })

  const searchItems = computed(() => {
    const types = [...new Set(sites.value.map((s) => s.siteType).filter(Boolean))]
    return [
      {
        label: '站点名称',
        key: 'keyword',
        type: 'input',
        props: { placeholder: '请输入站点名称', clearable: true }
      },
      {
        label: '网站类型',
        key: 'siteType',
        type: 'select',
        props: {
          placeholder: '全部类型',
          clearable: true,
          options: [{ label: '全部类型', value: '' }, ...types.map((t: any) => ({ label: t, value: t }))]
        }
      },
      {
        label: '状态',
        key: 'status',
        type: 'select',
        props: {
          placeholder: '全部状态',
          clearable: true,
          options: [
            { label: '全部状态', value: '' },
            { label: '空闲', value: 'IDLE' },
            { label: '抓取中', value: 'RUNNING' }
          ]
        }
      },
    ]
  })

  const filteredSites = computed(() => {
    const kw = String(filters.keyword || '').trim().toLowerCase()
    return sites.value.filter((s) => {
      if (filters.siteType && s.siteType !== filters.siteType) return false
      const running = s.latestRunStatus === 'RUNNING' || s.latestRunStatus === 'PENDING'
      if (filters.status === 'RUNNING' && !running) return false
      if (filters.status === 'IDLE' && running) return false
      if (!kw) return true
      return [s.name, s.siteCode, s.homeUrl].some((v) => String(v || '').toLowerCase().includes(kw))
    })
  })
  const pagedSites = computed(() => {
    const start = (page.value - 1) * pageSize
    return filteredSites.value.slice(start, start + pageSize)
  })

  const typeTag = (t: string) => (t === '国家级' ? 'danger' : t === '市级' ? 'primary' : t === '区级' ? 'success' : 'info')
  function formatNum(v: any) { return Number(v || 0).toLocaleString('zh-CN') }
  function formatTime(v: any) {
    if (!v) return '—'
    const d = new Date(v)
    return Number.isNaN(d.getTime()) ? String(v) : d.toLocaleString('zh-CN')
  }
  const onSearch = () => { page.value = 1 }

  const load = async () => {
    loading.value = true
    try {
      const data = await fetchAdminSources()
      sites.value = Array.isArray(data) ? data : []
    } catch (e: any) {
      ElMessage.error(e?.message || '暂时无法读取采集服务，请稍后重试')
    } finally {
      loading.value = false
    }
  }

  const openSite = (siteCode: string) => {
    router.push({ name: 'PolicySourceSite', params: { siteCode } })
  }

  const siteDialogVisible = ref(false)
  const siteDialogMode = ref<'create' | 'edit'>('create')
  const editingSiteCode = ref('')
  const savingSite = ref(false)
  const siteForm = reactive<Record<string, any>>({
    siteCode: '', name: '', siteType: '市级', homeUrl: '', sourceId: ''
  })
  const siteFormItems = computed(() => [
    { label: '站点名称', key: 'name', type: 'input', props: { placeholder: '请输入站点名称', maxlength: 100 } },
    {
      label: '站点编码', key: 'siteCode', type: 'input',
      props: { placeholder: '如 bjpolicy（字母/数字/下划线）', disabled: siteDialogMode.value === 'edit', maxlength: 64 }
    },
    {
      label: '网站类型', key: 'siteType', type: 'select',
      props: {
        placeholder: '请选择网站类型',
        options: [
          { label: '市级', value: '市级' },
          { label: '区级', value: '区级' },
          { label: '国家级', value: '国家级' },
          { label: '其他', value: '其他' }
        ]
      }
    },
    { label: '官网地址', key: 'homeUrl', type: 'input', props: { placeholder: 'https://www.example.gov.cn/', clearable: true } },
    { label: '数据源标识', key: 'sourceId', type: 'input', props: { placeholder: '可选，默认同站点编码', clearable: true } }
  ])

  const openCreateSite = () => {
    siteDialogMode.value = 'create'
    editingSiteCode.value = ''
    Object.assign(siteForm, { siteCode: '', name: '', siteType: '市级', homeUrl: '', sourceId: '' })
    siteDialogVisible.value = true
  }
  const openEditSite = (row: any) => {
    siteDialogMode.value = 'edit'
    editingSiteCode.value = row.siteCode
    Object.assign(siteForm, {
      siteCode: row.siteCode || '', name: row.name || '', siteType: row.siteType || '市级',
      homeUrl: row.homeUrl || '', sourceId: row.sourceId || ''
    })
    siteDialogVisible.value = true
  }
  const submitSite = async () => {
    if (!String(siteForm.name || '').trim()) return ElMessage.warning('请输入站点名称')
    if (siteDialogMode.value === 'create' && !String(siteForm.siteCode || '').trim())
      return ElMessage.warning('请输入站点编码')
    savingSite.value = true
    try {
      const payload = {
        name: String(siteForm.name || '').trim(),
        siteType: siteForm.siteType || '市级',
        homeUrl: String(siteForm.homeUrl || '').trim(),
        sourceId: String(siteForm.sourceId || '').trim()
      }
      if (siteDialogMode.value === 'create') {
        await createAdminSource({ ...payload, siteCode: String(siteForm.siteCode || '').trim() })
        ElMessage.success('站点已新增')
      } else {
        await updateAdminSource(editingSiteCode.value, payload)
        ElMessage.success('站点信息已保存')
      }
      siteDialogVisible.value = false
      await load()
    } catch (e: any) {
      ElMessage.error(e?.message || '保存站点失败')
    } finally {
      savingSite.value = false
    }
  }

  onMounted(load)
</script>
