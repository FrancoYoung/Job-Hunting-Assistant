<script setup lang="ts">
import netease from '../assets/netease-brand.png'
import lenovo from '../assets/lenovo-brand.jpg'
const props = defineProps<{ brand?: 'netease' | 'lenovo' | 'tme'; name: string }>()
</script>
<template>
  <span class="company-logo">
    <span v-if="props.brand === 'netease'" role="img" :aria-label="`${name}标识`" class="netease-logo" :style="{ backgroundImage: `url(${netease})` }"></span>
    <img v-else-if="props.brand === 'lenovo'" :src="lenovo" :alt="`${name}标识`" width="124" height="40">
    <span v-else class="brand-mark" :class="{ 'brand-mark-tme': props.brand === 'tme' }" role="img" :aria-label="`${name}标识`">{{ props.brand === 'tme' ? 'TME' : name.slice(0, 1) }}</span>
  </span>
</template>
<style scoped>
.company-logo{display:grid;place-items:center;flex-shrink:0;width:64px;height:64px;border:1px solid #eff2f0;border-radius:10px;background:#fff;overflow:hidden}.company-logo img{width:56px;height:auto;object-fit:contain}.netease-logo{width:56px;height:12px;background-repeat:no-repeat;background-position:0 0;background-size:224px 224px}.brand-mark{display:grid;place-items:center;width:100%;height:100%;font-size:24px;font-weight:700;letter-spacing:.04em;color:#236c50;background:#edf7f1}.brand-mark-tme{font-size:18px;color:#fff;background:#ef6c3d}
</style>
