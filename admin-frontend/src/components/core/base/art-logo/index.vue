<!-- 系统 logo（政策通） -->
<template>
  <div class="flex-cc">
    <img :style="logoStyle" :src="logoUrl" alt="政策通" class="w-full h-full object-contain" />
  </div>
</template>

<script setup lang="ts">
  import logoUrl from '@imgs/common/logo.svg'

  defineOptions({ name: 'ArtLogo' })

  interface Props {
    /** logo 大小 */
    size?: number | string
  }

  const props = withDefaults(defineProps<Props>(), {
    size: 36
  })

  const logoStyle = computed(() => ({ width: `${props.size}px` }))
</script>
