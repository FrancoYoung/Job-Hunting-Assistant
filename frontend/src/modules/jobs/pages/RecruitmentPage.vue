<script setup lang="ts">
import ModuleWorkspace from '@/shared/components/ModuleWorkspace.vue'
const links = [{"to":"/jobs","title":"岗位方向与匹配"},{"to":"/jobs/jd","title":"JD 分析"},{"to":"/jobs/recruitment","title":"招聘职位"},{"to":"/admin/jobs","title":"岗位数据管理"}]
</script>
<template>
  <ModuleWorkspace owner="C" title="招聘职位" description="采集与手工职位的筛选及详情" endpoint="/api/jobs/status" :links="links"></ModuleWorkspace>
</template>
