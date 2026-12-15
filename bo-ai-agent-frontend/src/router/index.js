import { createRouter, createWebHistory } from 'vue-router'

const routes = [
  {
    path: '/',
    name: 'Home',
    component: () => import('../views/PolicyChat.vue'),
    meta: {
      title: '政策通 · 北京政策助手',
      description:
        '北京政策智能助手平台提供政策问答和信息采集研究员服务，帮您快速了解北京最新政策'
    }
  },
  {
    path: '/policy-chat',
    name: 'PolicyChat',
    redirect: (to) => ({ path: '/', query: to.query })
  },
  {
    path: '/research-agent',
    name: 'ResearchAgent',
    redirect: (to) => ({ path: '/', query: to.query })
  },
  {
    path: '/docs',
    name: 'Documentation',
    component: () => import('../views/Documentation.vue'),
    meta: {
      title: '文档 - 政策通',
      description: '政策通使用文档：快速开始、使用指南和常见问题'
    }
  },
  {
    path: '/about',
    name: 'About',
    component: () => import('../views/About.vue'),
    meta: {
      title: '关于 - 政策通',
      description: '了解政策通：AI 驱动的政策咨询平台，让每个人都能读懂政策'
    }
  },
  {
    path: '/admin',
    name: 'Admin',
    component: () => import('../views/Admin.vue'),
    meta: {
      title: '管理后台 - 政策通',
      description: '政策通数据资源与存储管理后台（仅管理员）'
    }
  }
]

const router = createRouter({
  history: createWebHistory(),
  routes
})

// 全局导航守卫，设置文档标题
router.beforeEach((to, from, next) => {
  // 设置页面标题
  if (to.meta.title) {
    document.title = to.meta.title
  }
  next()
})

export default router
