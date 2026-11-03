<script setup lang="ts">
import { computed } from 'vue'
import { RouterLink, useRoute } from 'vue-router'

const route = useRoute()
const creating = computed(() => route.path === '/resumes' && route.query.new === '1')
const editing = computed(() => route.path === '/resumes/editor')
const links = computed(() => [
  { to: '/resumes', title: '我的简历', active: route.path.startsWith('/resumes') && route.query.new !== '1' },
  { to: '/resumes?new=1', title: '新建简历', active: route.path === '/resumes' && route.query.new === '1' },
])
</script>

<template>
  <nav class="resume-subnavigation" aria-label="简历导航">
    <div class="subnavigation-inner">
      <template v-if="creating"><span class="creation-label">从模版创建</span><RouterLink to="/resumes" class="back-to-library">返回我的简历</RouterLink></template>
      <template v-else-if="editing"><span class="creation-label editor-label">编辑简历</span><RouterLink to="/resumes" class="back-to-library editor-back">返回我的简历</RouterLink></template>
      <template v-else>
        <RouterLink v-for="link in links" :key="link.to" :to="link.to" custom v-slot="{ href, navigate }">
          <a :href="href" :class="{ 'is-active': link.active }" :aria-current="link.active ? 'page' : undefined" @click="navigate">{{ link.title }}</a>
        </RouterLink>
      </template>
    </div>
  </nav>
</template>

<style scoped>
.resume-subnavigation { position: sticky; top: 0; z-index: 20; flex-shrink: 0; width: 100%; background: #fff; border-bottom: 1px solid #dce5de; box-shadow: 0 2px 6px rgb(25 61 44 / 5%); }
.subnavigation-inner { display: flex; align-items: center; gap: 28px; max-width: 1440px; margin: 0 auto; padding: 0 32px; overflow-x: auto; }
.creation-label { flex-shrink: 0; padding: 16px 0; color: #294436; font-size: 19px; font-weight: 600; white-space: nowrap; }
a.back-to-library { color: #1d6b50; border-bottom: 0; padding: 16px 0; }
a.editor-back { display: inline-flex; align-items: center; padding: 8px 14px; border: 0; line-height: 1.4; }
a { flex-shrink: 0; display: block; padding: 16px 2px 13px; border-bottom: 3px solid transparent; color: #657b6c; font-size: 14px; text-decoration: none; white-space: nowrap; }
a:hover { color: #1d6b50; }
a.is-active { color: #1d6b50; border-bottom-color: #1d6b50; font-weight: 600; }
@media (max-width: 800px) { .subnavigation-inner { padding: 0 24px; } }
@media (max-width: 600px) { .subnavigation-inner { gap: 24px; padding: 0 16px; } a { padding-top: 14px; padding-bottom: 11px; font-size: 13px; } }
</style>
