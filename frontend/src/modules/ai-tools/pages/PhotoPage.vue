<script setup lang="ts">
import ModuleWorkspace from '@/shared/components/ModuleWorkspace.vue'
const links = [{"to":"/ai-tools","title":"AI 简历优化"},{"to":"/ai-tools/photo","title":"AI 证件照"}]
</script>
<template>
  <ModuleWorkspace owner="E" title="AI 证件照" description="独立上传、生成预览、原图删除与结果管理" endpoint="/api/ai-tools/status" :links="links"></ModuleWorkspace>
</template>
