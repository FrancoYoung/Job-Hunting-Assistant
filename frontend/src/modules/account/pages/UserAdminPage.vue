<script setup lang="ts">
import ModuleWorkspace from '@/shared/components/ModuleWorkspace.vue'
const links = [{"to":"/account","title":"账号与登录"},{"to":"/admin/users","title":"用户管理"}]
</script>
<template>
  <ModuleWorkspace owner="A" title="用户管理" description="账号状态、禁用与删除编排" endpoint="/api/account/status" :links="links"></ModuleWorkspace>
</template>
