<script setup lang="ts">
import ModuleWorkspace from '@/shared/components/ModuleWorkspace.vue'
const links = [{"to":"/ai-tools","title":"AI 简历优化"},{"to":"/ai-tools/photo","title":"AI 证件照"}]
</script>
<template>
  <ModuleWorkspace owner="E" title="AI 简历优化" description="会话管理、修改清单、事实校验与评分" endpoint="/api/ai-tools/status" :links="links"></ModuleWorkspace>
</template>
