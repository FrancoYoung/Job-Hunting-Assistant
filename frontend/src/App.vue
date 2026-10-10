<script setup lang="ts">
import { RouterLink, RouterView } from 'vue-router'
const links = [{ to: '/account', title: '账号与权限', owner: 'A' },
{ to: '/profile', title: '个人经历库', owner: 'B' },
{ to: '/jobs', title: '岗位与匹配', owner: 'C' },
{ to: '/resumes', title: '简历工作台', owner: 'D' },
{ to: '/ai-tools', title: 'AI 优化与工具', owner: 'E' }]
</script>
<template>
  <div class="app-shell">
    <aside class="sidebar">
      <div class="brand"><span class="brand-mark">J</span><div>求职助手<small>Job Hunting Assistant</small></div></div>
      <p class="nav-label">团队开发工作区</p>
      <nav aria-label="业务模块"><RouterLink v-for="link in links" :key="link.to" :to="link.to"><span>{{ link.title }}</span><small>{{ link.owner }}</small></RouterLink></nav>
      <div class="sidebar-note">五个模块 · 同一份事实库<br>模块负责人独立开发，公开接口协作。</div>
    </aside>
    <div class="content-shell"><header class="topbar"><span>大学生智能求职助手</span><span class="badge">开发骨架</span></header><main><RouterView /></main></div>
  </div>
</template>
