<script setup lang="ts">
import ModuleWorkspace from '@/shared/components/ModuleWorkspace.vue'
const links = [{"to":"/account","title":"账号与登录"},{"to":"/admin/users","title":"用户管理"}]
</script>
<template>
  <ModuleWorkspace owner="A" title="账号与登录" description="注册、登录、退出与游客登录续接" endpoint="/api/account/status" :links="links"></ModuleWorkspace>
</template>
