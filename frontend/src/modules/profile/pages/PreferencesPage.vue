<script setup lang="ts">
import ModuleWorkspace from '@/shared/components/ModuleWorkspace.vue'
const links = [{"to":"/profile","title":"个人经历库"},{"to":"/profile/import","title":"PDF 导入核对"},{"to":"/profile/preferences","title":"求职偏好"}]
</script>
<template>
  <ModuleWorkspace owner="B" title="求职偏好" description="岗位、城市、到岗时间和实习时长" endpoint="/api/profile/status" :links="links"></ModuleWorkspace>
</template>
