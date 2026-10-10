<script setup lang="ts">
import ModuleWorkspace from '@/shared/components/ModuleWorkspace.vue'
const links = [{"to":"/resumes","title":"我的简历"},{"to":"/resumes/editor","title":"简历工作台"},{"to":"/resumes/versions","title":"简历版本"}]
</script>
<template>
  <ModuleWorkspace owner="D" title="我的简历" description="新建、复制、重命名与删除" endpoint="/api/resume/status" :links="links"></ModuleWorkspace>
</template>
