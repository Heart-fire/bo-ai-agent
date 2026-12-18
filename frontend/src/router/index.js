import { createRouter, createWebHistory } from 'vue-router'

const routes = [
  {
    path: '/',
    name: 'Home',
    component: () => import('../views/PolicyChat.vue'),
    meta: {
      title: '政策通 · 政策问答与写作助手',
      description:
        '政策智能问答与写作平台，基于已入库政策资料回答申请条件、办理材料与政策变化，回答附原文引用'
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
