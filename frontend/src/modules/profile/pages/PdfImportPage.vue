<script setup lang="ts">
import ModuleWorkspace from '@/shared/components/ModuleWorkspace.vue'
const links = [{"to":"/profile","title":"个人经历库"},{"to":"/profile/import","title":"PDF 导入核对"},{"to":"/profile/preferences","title":"求职偏好"}]
</script>
<template>
  <ModuleWorkspace owner="B" title="PDF 导入核对" description="解析候选、人工检查、确认与原件删除" endpoint="/api/profile/status" :links="links"></ModuleWorkspace>
</template>
