<template>
  <ElConfigProvider
    size="default"
    :locale="locales[language]"
    :z-index="3000"
    :card="{
      shadow: 'never'
    }"
  >
    <RouterView></RouterView>
  </ElConfigProvider>
</template>

<script setup lang="ts">
  import { useUserStore } from './store/modules/user'
  import { useSettingStore } from './store/modules/setting'
  import zh from 'element-plus/es/locale/lang/zh-cn'
  import en from 'element-plus/es/locale/lang/en'
  import { toggleTransition } from './utils/ui/animation'
  import { checkStorageCompatibility } from './utils/storage'
  import { initializeTheme } from './hooks/core/useTheme'

  const userStore = useUserStore()
  const { language } = storeToRefs(userStore)

  const locales = {
    zh: zh,
    en: en
  }

  onBeforeMount(() => {
    toggleTransition(true)
    initializeTheme()
    // 盒子主题模式（原先由设置面板组件初始化，面板移除后在此统一设置）
    const settingStore = useSettingStore()
    document.documentElement.setAttribute(
      'data-box-mode',
      settingStore.boxBorderMode ? 'border-mode' : 'shadow-mode'
    )
  })

  onMounted(() => {
    checkStorageCompatibility()
    toggleTransition(false)
  })
</script>
