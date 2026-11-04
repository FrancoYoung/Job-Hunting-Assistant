<script setup lang="ts">
import { computed, ref } from 'vue'
import { RouterLink } from 'vue-router'
import type { ResumeSummary } from '../api/types'
import { filterResumesByName } from '../model/resumeSearch'

const props = defineProps<{ items: ResumeSummary[]; busy: boolean; error: string; deleteId: string }>()
const emit = defineEmits<{ create: []; refresh: []; copy: [item: ResumeSummary]; remove: [item: ResumeSummary]; cancelDelete: [] }>()
const search = ref('')
const filtered = computed(() => filterResumesByName(props.items, search.value))
const resultLabel = computed(() => search.value.trim() ? `找到 ${filtered.value.length} 份简历，共 ${props.items.length} 份` : `共 ${props.items.length} 份简历`)
</script>

<template>
  <section class="resume-library" aria-label="简历工作台">
    <header class="library-toolbar">
      <form class="library-search" role="search" @submit.prevent>
        <label for="resume-name-search">搜索我的简历</label>
        <input id="resume-name-search" v-model="search" type="search" placeholder="按简历名称搜索" aria-controls="resume-library-list" autocomplete="off">
        <button v-if="search" type="button" class="clear-search" @click="search = ''">清空</button>
      </form>
    </header>
    <div class="library-body">
      <aside class="library-sidebar" aria-label="简历管理">
        <button type="button" class="create-resume" :disabled="busy" @click="emit('create')">新建简历</button>
        <nav class="library-tools" aria-labelledby="resume-tools-title">
          <h2 id="resume-tools-title">工具栏</h2>
          <RouterLink class="photo-tool" to="/ai-tools/photo">证件照工具 <span aria-hidden="true">→</span></RouterLink>
        </nav>
      </aside>
      <section class="library-content" aria-labelledby="my-resumes-title">
        <header class="library-heading">
          <div><h1 id="my-resumes-title">我的简历</h1><p v-if="!busy" class="result-count" role="status" aria-live="polite">{{ resultLabel }}</p></div>
          <button type="button" class="refresh-list" :disabled="busy" @click="emit('refresh')">{{ busy ? '正在刷新…' : '刷新列表' }}</button>
        </header>
        <p v-if="error" class="library-error" role="alert">{{ error }}</p>
        <p v-if="busy && !items.length" class="library-empty" role="status">正在读取简历…</p>
        <div v-else-if="!items.length && !error" class="library-empty">
          <h2>还没有简历</h2><p>从已确认经历开始，创建你的第一份简历。</p>
          <button type="button" class="create-resume" @click="emit('create')">创建第一份简历</button>
        </div>
        <div v-else-if="!filtered.length && items.length" class="library-empty" role="status">
          <h2>未找到匹配的简历</h2><p>试试其他名称，或清空搜索查看全部简历。</p>
          <button type="button" class="refresh-list" @click="search = ''">清空搜索</button>
        </div>
        <div id="resume-library-list" class="resume-file-list" role="list" aria-label="我的简历列表">
          <div v-if="filtered.length" class="library-columns" aria-hidden="true"><span>简历名称</span><span class="storage-column">保存位置</span><span>最近修改</span><span>操作</span></div>
          <article v-for="item in filtered" :key="item.id" class="resume-file-row" role="listitem">
            <div class="resume-file-title"><RouterLink class="resume-name" :to="{ path: '/resumes/editor', query: { id: item.id } }">{{ item.name }}</RouterLink><small class="compact-storage">{{ item.storageMode === 'MYSQL' ? '已保存到账号' : '内存联调 · 后端重启失效' }}</small></div>
            <span class="storage-column storage-label">{{ item.storageMode === 'MYSQL' ? '已保存到账号' : '内存联调 · 后端重启失效' }}</span>
            <time class="modified-at" :datetime="item.updatedAt">{{ new Date(item.updatedAt).toLocaleString('zh-CN', { year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', hour12: false }) }}</time>
            <div class="file-actions">
              <RouterLink :to="{ path: '/resumes/editor', query: { id: item.id } }">编辑简历</RouterLink>
              <RouterLink :to="{ path: '/resumes/versions', query: { id: item.id } }">历史版本</RouterLink>
              <button type="button" :disabled="busy" @click="emit('copy', item)">复制</button>
              <button type="button" class="delete-resume" :disabled="busy" @click="emit('remove', item)">{{ deleteId === item.id ? '确认删除' : '删除' }}</button>
              <button v-if="deleteId === item.id" type="button" @click="emit('cancelDelete')">取消</button>
              <small v-if="deleteId === item.id" class="delete-notice">将删除此简历及全部历史版本。</small>
            </div>
          </article>
        </div>
      </section>
    </div>
  </section>
</template>

<style scoped>
.resume-library { min-height: calc(100vh - 85px); display: flex; flex-direction: column; color: #263d34; background: #fff; }
.library-toolbar { padding: 18px 28px; background: #eef2ef; border-bottom: 1px solid #dfe7e1; }
.library-search { position: relative; display: flex; align-items: center; gap: 20px; max-width: 840px; margin: 0 auto; }
.library-search label { flex-shrink: 0; font-size: 13px; color: #496454; }
.library-search input { width: 100%; min-width: 0; height: 42px; padding: 0 72px 0 16px; border: 1px solid #d6e1d9; border-radius: 7px; background: #fff; font: inherit; font-size: 14px; color: #263d34; }
.library-search input:focus { outline: 2px solid #4c9574; outline-offset: 2px; }
.clear-search { position: absolute; right: 12px; padding: 5px; border: 0; background: transparent; color: #386c50; font-size: 12px; }
.library-body { flex: 1; display: grid; grid-template-columns: 204px minmax(0, 1fr); }
.library-sidebar { padding: 24px 18px; background: #f5f7f5; border-right: 1px solid #e0e7e1; }
.create-resume { display: inline-flex; justify-content: center; align-items: center; min-height: 42px; padding: 10px 22px; border: 1px solid #1d6b50; border-radius: 6px; background: #1d6b50; color: #fff; font: inherit; font-size: 14px; font-weight: 600; }
.create-resume:hover { background: #185c45; }
.library-sidebar .create-resume { width: 100%; }
.library-tools { margin-top: 26px; padding-top: 20px; border-top: 1px solid #e0e7e1; }
.library-tools h2 { margin: 0 0 10px; color: #76867a; font-size: 13px; font-weight: 500; }
.photo-tool { display: flex; align-items: center; justify-content: space-between; gap: 12px; min-height: 42px; padding: 10px 12px; border-radius: 6px; color: #1d6b50; font-size: 14px; text-decoration: none; }
.photo-tool:hover { background: #e7eee9; }
.photo-tool:focus-visible { outline: 2px solid #4c9574; outline-offset: 2px; }
.library-content { min-width: 0; padding: 28px 32px 60px; }
.library-heading { display: flex; align-items: flex-start; justify-content: space-between; gap: 16px; margin-bottom: 26px; }
h1 { margin: 0; font-size: 24px; line-height: 1.4; font-weight: 650; letter-spacing: 0; }
.result-count { margin: 7px 0 0; color: #7b8b81; font-size: 12px; }
.refresh-list { min-height: 34px; padding: 7px 12px; border: 1px solid #d9e2dc; border-radius: 5px; background: #fff; color: #526d5c; font: inherit; font-size: 12px; }
.library-columns, .resume-file-row { display: grid; grid-template-columns: minmax(140px, 1fr) 105px 140px minmax(220px, auto); align-items: center; gap: 18px; }
.library-columns { padding: 0 0 13px; border-bottom: 1px solid #e9eeea; color: #76867a; font-size: 12px; }
.resume-file-row { min-height: 84px; padding: 18px 0; border-bottom: 1px solid #edf1ed; }
.resume-file-row:hover { background: #f8fbf9; }
.resume-file-title { min-width: 0; }
.compact-storage { display: none; margin-top: 4px; color: #839087; font-size: 11px; line-height: 1.6; }
.resume-name { color: #263d34; font-size: 14px; font-weight: 500; text-decoration: none; overflow-wrap: anywhere; line-height: 1.6; }
.resume-name:hover { color: #1d6b50; text-decoration: underline; }
.storage-label, .modified-at { color: #839087; font-size: 12px; line-height: 1.7; }
.file-actions { display: flex; align-items: center; flex-wrap: wrap; gap: 10px 12px; }
.file-actions a, .file-actions button { padding: 3px 0; border: 0; background: transparent; color: #416d54; font: inherit; font-size: 12px; text-decoration: none; white-space: nowrap; }
.file-actions a:hover, .file-actions button:hover { text-decoration: underline; }
.file-actions .delete-resume { color: #aa514a; }
.delete-notice { flex-basis: 100%; color: #aa514a; font-size: 11px; }
.library-empty { padding: 90px 20px; text-align: center; color: #819084; }
.library-empty h2 { font-size: 20px; color: #36523f; }
.library-empty p { font-size: 13px; margin-bottom: 24px; }
.library-error { padding: 12px 16px; border: 1px solid #ecd1cb; border-radius: 6px; color: #a3483f; background: #fff7f5; font-size: 13px; }
@media (max-width: 1150px) { .library-columns, .resume-file-row { grid-template-columns: minmax(140px, 1fr) 132px 210px; gap: 14px; } .storage-column { display: none; } .compact-storage { display: block; } }
@media (max-width: 900px) { .library-body { grid-template-columns: 174px minmax(0, 1fr); } .library-content { padding: 26px 24px; } .library-columns { display: none; } .resume-file-row { grid-template-columns: minmax(0, 1fr) auto; } .file-actions { grid-column: 1 / -1; } }
@media (max-width: 600px) { .library-toolbar { padding: 16px; } .library-search { gap: 0; } .library-search label { position: absolute; width: 1px; height: 1px; overflow: hidden; clip-path: inset(50%); } .library-body { grid-template-columns: minmax(0, 1fr); } .library-sidebar { display: flex; flex-direction: column; align-items: stretch; padding: 16px; border-right: 0; border-bottom: 1px solid #e0e7e1; } .library-tools { margin-top: 18px; padding-top: 16px; } .library-content { padding: 26px 20px; } .resume-file-row { grid-template-columns: minmax(0, 1fr); gap: 8px; } .file-actions { grid-column: auto; } .library-empty { padding: 56px 8px; } }
</style>
