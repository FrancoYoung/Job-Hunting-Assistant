<script setup lang="ts">
defineProps<{ id: string; title: string }>()
</script>
<template>
  <section v-if="id" role="status" class="saved-target">
    <strong>已保存岗位目标：{{ title }}</strong>
    <p>可以继续比较其他岗位。简历模块尚待接入此目标，当前步骤不会生成简历。</p>
    <details><summary>查看目标引用</summary><code>{{ id }}</code></details>
  </section>
</template>
<style scoped>
.saved-target { padding: 16px; margin: 18px 0; border: 1px solid #aac4b8; border-radius: 8px; background: #edf5f0; }
p { line-height: 1.7; } code { overflow-wrap: anywhere; } summary { cursor: pointer; }
</style>
