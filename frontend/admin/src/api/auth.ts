import request from '@/utils/http'
import { HttpError } from '@/utils/http/error'
import { ApiStatus } from '@/utils/http/status'

/** 管理员登录（复用政策通账号体系，会话 Cookie 由浏览器携带） */
export function fetchLogin(params: Api.Auth.LoginParams) {
  return request.post<Api.Auth.LoginResponse>({
    url: '/api/ai/auth/login',
    data: { username: params.userName, password: params.password },
    showErrorMessage: false
  })
}

/** 获取当前登录用户信息并校验管理员角色。 */
export function fetchGetUserInfo() {
  return request
    .get<any>({ url: '/api/ai/auth/me', showErrorMessage: false })
    .then((me) => {
      if (!me?.authenticated) throw new HttpError('请先登录管理员账号', ApiStatus.unauthorized)
      if (me.role !== 'ADMIN') throw new HttpError('需要管理员权限', ApiStatus.unauthorized)
      return {
        userId: String(me.id ?? ''),
        userName: me.displayName || me.username,
        nickName: me.displayName || me.username,
        email: me.username ? `@${me.username}` : '',
        avatar: me.avatarUrl ? `/api${me.avatarUrl}` : '/admin/logo.svg',
        roles: ['R_SUPER', 'R_ADMIN'],
        buttons: []
      } as unknown as Api.Auth.UserInfo
    })
}

/** 退出登录：清理服务端会话 */
export function fetchLogout() {
  return request.post({ url: '/api/ai/auth/logout', showErrorMessage: false })
}
