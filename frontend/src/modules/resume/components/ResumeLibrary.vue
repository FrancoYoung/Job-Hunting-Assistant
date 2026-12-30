<script setup lang="ts">
import { computed, ref } from 'vue'
import { RouterLink } from 'vue-router'
import type { ResumeSummary } from '../api/types'
import ResumeFileList from './ResumeFileList.vue'
import '@/styles/hero-scenery.css'

const props = defineProps<{ items: ResumeSummary[]; busy: boolean; error: string; deleteId: string }>()
const emit = defineEmits<{ create: []; refresh: []; copy: [item: ResumeSummary]; remove: [item: ResumeSummary]; cancelDelete: [] }>()
const search = ref('')
const searchInput = ref<HTMLInputElement | null>(null)
const latest = computed(() => {
  let newest: ResumeSummary | undefined
  let latestTime = -Infinity
  for (const item of props.items) {
    const time = Date.parse(item.updatedAt)
    if (time > latestTime) {
      newest = item
      latestTime = time
    }
  }
  return newest
})
const dateFormat = new Intl.DateTimeFormat('zh-CN', { year: 'numeric', month: 'long', day: 'numeric' })
function clearSearch() {
  search.value = ''
  searchInput.value?.focus()
}
</script>

<template>
  <section class="resume-library" aria-labelledby="my-resumes-title">
    <header class="library-cover">
      <div class="hero-scenery" aria-hidden="true"></div>
      <div class="library-frame cover-grid">
        <div class="cover-intro">
          <h1 id="my-resumes-title">我的简历</h1>
          <p>为不同岗位准备简历，在这里继续编辑、查找和管理版本。</p>
          <div class="cover-actions">
            <button type="button" class="create-action" :disabled="busy" @click="emit('create')">
              <span class="plus-icon" aria-hidden="true"></span>新建简历
            </button>
            <RouterLink class="photo-action" to="/ai-tools/photo">证件照工具 <span aria-hidden="true">↗</span></RouterLink>
          </div>
        </div>

        <aside class="recent-card" :aria-label="latest ? '最近编辑' : '简历素材'">
          <div class="paper-stack" aria-hidden="true">
            <span class="back-page"></span>
            <span class="front-page"><i class="paper-avatar"></i><i class="paper-heading"></i><i class="paper-text"></i></span>
          </div>
          <div v-if="latest" class="recent-copy">
            <h2>最近编辑</h2>
            <p class="recent-name" :title="latest.name">{{ latest.name }}</p>
            <time :datetime="latest.updatedAt">{{ dateFormat.format(new Date(latest.updatedAt)) }}修改</time>
            <RouterLink class="card-link" :to="{ path: '/resumes/editor', query: { id: latest.id } }">继续编辑 <span aria-hidden="true">→</span></RouterLink>
          </div>
          <div v-else class="recent-copy">
            <h2>简历素材</h2>
            <p class="recent-name">我的经历</p>
            <p class="card-note">已确认的经历可以直接用于新建简历。</p>
            <RouterLink class="card-link" to="/profile">查看经历库 <span aria-hidden="true">→</span></RouterLink>
          </div>
        </aside>
      </div>
    </header>

    <div class="library-frame library-body">
      <ResumeFileList :items="items" :busy="busy" :error="error" :delete-id="deleteId" :search="search"
        @create="emit('create')" @refresh="emit('refresh')" @copy="emit('copy', $event)"
        @remove="emit('remove', $event)" @cancel-delete="emit('cancelDelete')" @clear-search="clearSearch">
        <template #search>
          <form class="library-search" role="search" aria-label="搜索简历文件" @submit.prevent>
            <span class="magnifier" aria-hidden="true"></span>
            <input id="resume-name-search" ref="searchInput" v-model="search" type="search" aria-label="按简历名称搜索"
              placeholder="按简历名称搜索" aria-controls="resume-library-list" autocomplete="off">
            <button v-if="search" type="button" class="clear-search" aria-label="清空搜索框" @click="clearSearch">×</button>
          </form>
        </template>
      </ResumeFileList>
    </div>
  </section>
</template>

<style scoped>
.resume-library {
  --ink: #152f4b;
  --secondary: #465e78;
  --blue: #1a52cc;
  --edge: 1px solid #ffffffed;
  --glass-shadow: inset 0 1px 1px #fff, 0 6px 24px #537fb51a;
  min-height: calc(100vh - 61px);
  padding-bottom: 56px;
  background: linear-gradient(140deg, #deedfc, #f4f8fe 63%, #eaf3fe);
  color: var(--ink);
  font-family: var(--jh-sans);
}
.library-frame { width: min(92%, 1360px); margin-inline: auto; }
.library-cover { position: relative; isolation: isolate; border-bottom: var(--edge); }
.cover-grid {
  display: grid;
  grid-template-columns: minmax(0, 1.32fr) minmax(360px, 1fr);
  align-items: center;
  gap: clamp(40px, 6vw, 96px);
  padding-block: clamp(30px, 3.3vw, 55px);
}
.cover-intro h1 { margin: 0; font-size: clamp(46px, 4vw, 62px); font-weight: 750; line-height: 1.14; letter-spacing: -.055em; }
.cover-intro p { margin: 12px 0 21px; color: var(--secondary); font-size: 15px; line-height: 1.65; }
.cover-actions { display: flex; flex-wrap: wrap; align-items: center; gap: 12px; }
.cover-actions :is(a, button) {
  display: inline-flex; align-items: center; justify-content: center; gap: 9px; min-height: 43px;
  padding: 0 18px; border-radius: 11px; font: 600 15px/1.5 var(--jh-sans); text-decoration: none;
}
.create-action {
  border: 1px solid #3673ff; color: #fff; background: linear-gradient(#2f77ff, #174fe1);
  box-shadow: inset 0 1px 1px #ffffff80, 0 3px 8px #326abd24;
}
.create-action:hover:not(:disabled) { background: linear-gradient(#246af4, #1346c9); }
.create-action:disabled { opacity: .62; cursor: default; }
.plus-icon { width: 12px; height: 12px; background: linear-gradient(white, white) center / 100% 2px no-repeat, linear-gradient(white, white) center / 2px 100% no-repeat; }
.photo-action { border: var(--edge); color: #254d77; background: #ffffff94; box-shadow: inset 0 1px 1px white; }
.photo-action:hover { background: #ffffffe3; }
.recent-card {
  display: grid; grid-template-columns: clamp(88px, 8vw, 122px) minmax(0, 1fr); align-items: center;
  gap: clamp(16px, 2vw, 30px); min-height: 158px; padding: 22px clamp(20px, 2.4vw, 36px);
  border: var(--edge); border-radius: 23px; background: linear-gradient(115deg, #ffffffb8, #ecf6ff75);
  box-shadow: var(--glass-shadow); -webkit-backdrop-filter: blur(16px); backdrop-filter: blur(16px);
}
.recent-copy { min-width: 0; }
.recent-copy h2 { margin: 0 0 5px; color: #476380; font-size: 13px; font-weight: 550; }
.recent-name { margin: 0; font-size: clamp(19px, 1.7vw, 25px); font-weight: 650; line-height: 1.35; letter-spacing: -.025em; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.recent-copy time, .card-note { display: block; margin: 5px 0 0; color: var(--secondary); font-size: 13px; line-height: 1.55; }
.card-link { display: inline-flex; align-items: center; gap: 6px; margin-top: 12px; color: var(--blue); font-size: 14px; font-weight: 600; text-decoration: none; }
.card-link:hover { text-decoration: underline; text-underline-offset: 3px; }
.paper-stack { position: relative; height: 112px; }
.back-page, .front-page { position: absolute; top: 9%; left: 50%; width: 63px; height: 89px; border: 1px solid #fff; border-radius: 6px; }
.back-page { transform: translateX(-64%) rotate(-13deg); background: linear-gradient(138deg,#c6e0ff,#9abff3); box-shadow: 0 5px 12px #33558824; }
.front-page { transform: translateX(-42%) rotate(9deg); background: linear-gradient(118deg,#fff,#eef6ff); box-shadow: 0 5px 14px #365e972b, inset 0 1px 2px #fff; }
.front-page i { position: absolute; display: block; border-radius: 2px; }
.paper-avatar { top: 12px; left: 10px; width: 13px; height: 16px; background: linear-gradient(145deg,#a4c8fc,#7da5e4); }
.paper-heading { top: 14px; left: 29px; width: 19px; height: 3px; background: #547ca7; box-shadow: 0 7px #c6d9ed; }
.paper-text { top: 37px; left: 10px; width: 40px; height: 2px; background: #84a9cf; box-shadow: 0 7px #cbddef, 0 13px #cbddef, 0 23px #84a9cf, 0 30px #cbddef; }
.library-body { padding-top: 24px; }
.library-search {
  display: flex; flex-grow: 1; align-items: center; gap: 10px; width: clamp(210px, 20vw, 300px); min-width: 0; min-height: 38px;
  padding: 0 11px 0 13px; border: 1px solid #c5d8ec; border-radius: 11px; background: #ffffffc9;
}
.library-search:focus-within { border-color: #5180d1; box-shadow: 0 0 0 2px #4a7ce82e; }
.magnifier { position: relative; flex: 0 0 13px; height: 13px; border: 1.7px solid #5f7893; border-radius: 50%; }
.magnifier::after { content: ''; position: absolute; width: 6px; height: 1.6px; right: -4px; bottom: -2px; transform: rotate(45deg); background: #5f7893; }
.library-search input { min-width: 0; width: 100%; height: 34px; padding: 0 3px; color: var(--ink); background: transparent; border: 0; font: 14px var(--jh-sans); }
.library-search input:focus-visible { outline: none; }
.library-search input::-webkit-search-cancel-button { appearance: none; }
.library-search input::placeholder { color: #5a7189; }
.clear-search { flex: none; width: 23px; height: 23px; padding: 0; background: #eaf3fd; color: #3b6084; border: 0; border-radius: 50%; font-size: 16px; line-height: 1; }
.cover-actions :focus-visible, .card-link:focus-visible, .clear-search:focus-visible { outline: 3px solid #3974d7; outline-offset: 3px; }
@media (max-width: 800px) {
  .cover-grid { grid-template-columns: minmax(0, 1fr); gap: 20px; padding-block: 24px; }
  .cover-intro h1 { font-size: clamp(34px, 7vw, 44px); }
  .cover-intro p { margin: 10px 0 16px; }
  .recent-card { min-height: 0; padding: 15px 16px; border-radius: 18px; }
  .library-body { padding-top: 16px; }
}
</style>
