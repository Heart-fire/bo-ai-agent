import { AppRouteRecord } from '@/types/router'
import { collectRoutes, qaRoutes } from './policy'

/** 导出所有模块化路由（政策通管理后台：问答管理 + 数据采集） */
export const routeModules: AppRouteRecord[] = [qaRoutes, collectRoutes]
