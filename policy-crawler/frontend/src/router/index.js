import { createRouter, createWebHashHistory } from 'vue-router'

// hash 模式：静态资源挂在 /collector/ 下，刷新子路由不需要服务端 fallback。
const routes = [
  { path: '/', redirect: '/sites' },
  {
    path: '/schedule',
    name: 'schedule',
    component: () => import('@/views/ScheduleView.vue'),
    meta: { title: '调度管理' }
  },
  {
    path: '/sites',
    name: 'sites',
    component: () => import('@/views/SiteList.vue'),
    meta: { title: '站点列表' }
  },
  {
    path: '/sites/:siteCode',
    name: 'site-detail',
    component: () => import('@/views/SiteDetail.vue'),
    meta: { title: '站点详情' }
  },
  {
    path: '/sites/:siteCode/batches/:id',
    name: 'batch-detail',
    component: () => import('@/views/BatchDetail.vue'),
    meta: { title: '抓取批次' }
  },
  { path: '/:pathMatch(.*)*', redirect: '/sites' }
]

export default createRouter({
  history: createWebHashHistory(),
  routes
})
