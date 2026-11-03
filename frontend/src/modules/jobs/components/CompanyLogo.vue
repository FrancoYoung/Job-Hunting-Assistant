<script setup lang="ts">
import netease from '../assets/netease-brand.png'
import lenovo from '../assets/lenovo-brand.jpg'
defineProps<{ brand?: 'netease' | 'lenovo'; name: string }>()
</script>
<template>
  <span v-if="brand" class="company-logo">
    <span v-if="brand === 'netease'" role="img" :aria-label="`${name}标识`" class="netease-logo" :style="{ backgroundImage: `url(${netease})` }"></span>
    <img v-else :src="lenovo" :alt="`${name}标识`" width="124" height="40">
  </span>
</template>
<style scoped>
.company-logo{display:grid;place-items:center;flex-shrink:0;width:64px;height:64px;border:1px solid #eff2f0;border-radius:10px;background:#fff;overflow:hidden}.company-logo img{width:56px;height:auto;object-fit:contain}.netease-logo{width:56px;height:12px;background-repeat:no-repeat;background-position:0 0;background-size:224px 224px}
</style>
