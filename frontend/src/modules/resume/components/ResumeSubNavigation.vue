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
  <nav class="resume-subnavigation" :class="{ 'creation-navigation': creating }" aria-label="简历导航">
    <div class="subnavigation-inner">
      <template v-if="creating"><span class="creation-label">从模板创建</span><RouterLink to="/resumes" class="back-to-library">返回我的简历</RouterLink></template>
      <template v-else-if="editing"><span class="creation-label">编辑简历</span><RouterLink to="/resumes" class="back-to-library">返回我的简历</RouterLink></template>
      <template v-else>
        <RouterLink v-for="link in links" :key="link.to" :to="link.to" custom v-slot="{ href, navigate }">
          <a :href="href" :class="{ 'is-active': link.active }" :aria-current="link.active ? 'page' : undefined" @click="navigate">{{ link.title }}</a>
        </RouterLink>
      </template>
    </div>
  </nav>
</template>

<style scoped>
.resume-subnavigation {
  position: sticky; top: 0; z-index: 20; flex-shrink: 0; width: 100%;
  border-bottom: 1px solid var(--glass-rim); background: linear-gradient(110deg, #f6fbffdb, #edf5ffbd);
  box-shadow: 0 2px 10px #526f990c;
  -webkit-backdrop-filter: var(--glass-blur); backdrop-filter: var(--glass-blur);
}
.subnavigation-inner { display: flex; align-items: center; gap: 24px; min-height: 44px; width: var(--header-frame); margin-inline: auto; }
.creation-label { color: #263f58; font: 650 15px/1.5 var(--jh-sans); white-space: nowrap; }
a { display: inline-flex; align-items: center; min-height: 40px; color: #49637e; font-size: 14px; text-decoration: none; white-space: nowrap; }
a:hover, a.is-active, .back-to-library { color: var(--header-accent); }
a.is-active { box-shadow: inset 0 -2px currentColor; font-weight: 600; }
.back-to-library:hover { text-decoration: underline; text-underline-offset: 3px; }
a:focus-visible { outline: 2px solid var(--header-accent); outline-offset: -2px; }
.creation-navigation {
  top: 8px;
  width: fit-content;
  margin: 14px 0 0 calc((100% - min(92%, 1360px)) / 2);
  border: 1px solid #ffffffde;
  border-radius: 22px;
  background: linear-gradient(115deg, #f5faffdf, #e0eeffdb);
  box-shadow: inset 0 1px 1px white, 0 2px 7px #628ab318;
  -webkit-backdrop-filter: blur(14px);
  backdrop-filter: blur(14px);
}
.creation-navigation .subnavigation-inner { width: auto; min-height: 0; gap: 3px; padding: 3px; }
.creation-navigation .creation-label, .creation-navigation .back-to-library { min-height: 0; padding: 6px 14px; color: #405b74; font-size: 13px; line-height: 17px; }
.creation-navigation .creation-label { border-radius: 18px; background: #ffffffd9; color: #1e51bd; }
.creation-navigation .back-to-library:hover { color: #174dcc; }
.creation-navigation a:focus-visible { outline: 2px solid #285fda; outline-offset: -2px; border-radius: 18px; }
@media (prefers-reduced-transparency: reduce) {
  .resume-subnavigation { background: #f1f7ff; -webkit-backdrop-filter: none; backdrop-filter: none; }
}
</style>
