<!-- 用户菜单：展示真实登录用户信息 -->
<template>
  <ElPopover
    ref="userMenuPopover"
    placement="bottom-end"
    :width="240"
    :hide-after="0"
    :offset="10"
    trigger="hover"
    :show-arrow="false"
    popper-class="user-menu-popover"
    popper-style="padding: 5px 16px;"
  >
    <template #reference>
      <img class="size-8.5 mr-5 c-p rounded-full object-cover max-sm:w-6.5 max-sm:h-6.5 max-sm:mr-[16px]" :src="avatarUrl" alt="avatar" />
    </template>
    <template #default>
      <div class="pt-3">
        <div class="flex-c pb-1 px-0">
          <img class="w-10 h-10 mr-3 ml-0 overflow-hidden rounded-full object-cover float-left" :src="avatarUrl" alt="avatar" />
          <div class="w-[calc(100%-60px)] h-full">
            <span class="block text-sm font-medium text-g-800 truncate">{{ userInfo.userName || '管理员' }}</span>
            <span class="block mt-0.5 text-xs text-g-500 truncate">{{ userInfo.email || '管理员' }}</span>
          </div>
        </div>
        <ul class="py-4 mt-3 border-t border-g-300/80">
          <li class="btn-item" @click="toDocs()">
            <ArtSvgIcon icon="ri:book-2-line" />
            <span>使用文档</span>
          </li>
          <li class="btn-item" @click="toGithub()">
            <ArtSvgIcon icon="ri:github-line" />
            <span>GitHub</span>
          </li>
          <div class="w-full h-px my-2 bg-g-300/80"></div>
          <div class="log-out c-p" @click="loginOut">退出登录</div>
        </ul>
      </div>
    </template>
  </ElPopover>
</template>

<script setup lang="ts">
  import { ElMessageBox } from 'element-plus'
  import { useUserStore } from '@/store/modules/user'
  import { fetchLogout } from '@/api/auth'

  defineOptions({ name: 'ArtUserMenu' })

  const userStore = useUserStore()
  const { getUserInfo: userInfo } = storeToRefs(userStore)
  const userMenuPopover = ref()

  const avatarUrl = computed(() => userInfo.value?.avatar || '/admin/logo.svg')

  const toDocs = (): void => {
    window.open('/docs', '_blank', 'noopener')
  }

  const toGithub = (): void => {
    window.open('https://github.com/Heart-fire/policy-tong', '_blank', 'noopener')
  }

  const closeUserMenu = (): void => {
    setTimeout(() => {
      userMenuPopover.value?.hide()
    }, 100)
  }

  const loginOut = (): void => {
    closeUserMenu()
    setTimeout(() => {
      ElMessageBox.confirm('您是否要退出登录？', '提示', {
        confirmButtonText: '确定',
        cancelButtonText: '取消',
        customClass: 'login-out-dialog'
      }).then(async () => {
        try { await fetchLogout() } catch { /* 网络异常也清理本地登录态 */ }
        userStore.logOut()
      })
    }, 200)
  }
</script>

<style scoped>
  @reference '@styles/core/tailwind.css';

  @layer components {
    .btn-item {
      @apply flex items-center p-2 mb-3 select-none rounded-md cursor-pointer last:mb-0;

      span {
        @apply text-sm;
      }

      .art-svg-icon {
        @apply mr-2 text-base;
      }

      &:hover {
        background-color: var(--art-gray-200);
      }
    }
  }

  .log-out {
    @apply py-1.5 mt-5 text-xs text-center border border-g-400 rounded-md transition-all duration-200 hover:shadow-xl;
  }
</style>
