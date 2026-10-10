<script setup lang="ts">
import ModuleWorkspace from '@/shared/components/ModuleWorkspace.vue'
const links = [{"to":"/profile","title":"个人经历库"},{"to":"/profile/import","title":"PDF 导入核对"},{"to":"/profile/preferences","title":"求职偏好"}]
</script>
<template>
  <ModuleWorkspace owner="B" title="个人经历库" description="经历录入、完整性检查与自定义模块" endpoint="/api/profile/status" :links="links"></ModuleWorkspace>
</template>
