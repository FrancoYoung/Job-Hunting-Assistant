<script setup lang="ts">
import { computed, ref, useId, watch } from 'vue'
import { RouterLink } from 'vue-router'
import type { ResumeSummary } from '../api/types'
import { filterResumesByName } from '../model/resumeSearch'

const props = defineProps<{
  items: ResumeSummary[]
  busy: boolean
  error: string
  deleteId: string
  search: string
}>()
const emit = defineEmits<{
  create: []
  refresh: []
  copy: [item: ResumeSummary]
  remove: [item: ResumeSummary]
  cancelDelete: []
  clearSearch: []
}>()
const listId = useId()
const openFile = ref('')
const filtered = computed(() => filterResumesByName(props.items, props.search))
const resultLabel = computed(() => props.search.trim()
  ? `找到 ${filtered.value.length} 份，共 ${props.items.length} 份`
  : `共 ${props.items.length} 份`)
const modifiedDate = new Intl.DateTimeFormat('zh-CN', { year: 'numeric', month: '2-digit', day: '2-digit' })
const modifiedTime = new Intl.DateTimeFormat('zh-CN', { hour: '2-digit', minute: '2-digit', hour12: false })
function displayTime(value: string, formatter: Intl.DateTimeFormat) {
  const time = Date.parse(value)
  return Number.isFinite(time) ? formatter.format(time) : '—'
}
function toggleActions(id: string) {
  if (props.deleteId) emit('cancelDelete')
  openFile.value = openFile.value === id ? '' : id
}
watch(filtered, items => {
  if (openFile.value && !items.some(item => item.id === openFile.value)) {
    openFile.value = ''
    if (props.deleteId) emit('cancelDelete')
  }
})
</script>

<template>
  <section class="library-content" aria-labelledby="files-title" :aria-busy="busy">
    <header class="library-heading">
      <div class="heading-copy">
        <h2 id="files-title">简历文件</h2>
        <span v-if="!busy && (!error || items.length)" class="result-count" role="status">{{ resultLabel }}</span>
      </div>
      <div class="heading-tools">
        <slot name="search" />
        <button class="refresh-list" type="button" :disabled="busy" @click="emit('refresh')">
          {{ busy ? '正在处理…' : '刷新列表' }}
        </button>
      </div>
    </header>

    <p v-if="error" class="library-error" role="alert">{{ error }}</p>
    <div id="resume-library-list">
      <p v-if="busy && !items.length" class="library-wait" role="status">正在读取简历…</p>
      <div v-else-if="!items.length && !error" class="library-empty">
        <span class="document-tile" aria-hidden="true"><i class="document-icon"></i></span>
        <h3>还没有简历</h3>
        <p>选择已确认的经历和模板，创建第一份简历。</p>
        <button class="empty-action" type="button" @click="emit('create')">创建第一份简历 <span aria-hidden="true">→</span></button>
      </div>
      <div v-else-if="items.length && !filtered.length" class="library-empty" role="status">
        <h3>未找到匹配的简历</h3>
        <p>换一个关键词，或清空搜索查看全部简历。</p>
        <button class="empty-action" type="button" @click="emit('clearSearch')">清空搜索</button>
      </div>
      <div v-else-if="filtered.length" class="file-index">
        <div class="file-grid library-columns" aria-hidden="true">
          <span>简历名称</span><span>保存位置</span><span>最近修改</span><span class="actions-title">操作</span>
        </div>
        <ul class="file-list" aria-label="我的简历列表">
          <li v-for="item in filtered" :key="item.id" class="file-record" :class="{ expanded: openFile === item.id }">
            <div class="file-grid resume-file-row">
              <div class="file-title">
                <span class="document-tile" aria-hidden="true"><i class="document-icon"></i></span>
                <RouterLink class="resume-name" :to="{ path: '/resumes/editor', query: { id: item.id } }">{{ item.name }}</RouterLink>
              </div>
              <span class="storage-label">
                {{ item.storageMode === 'MYSQL' ? '已同步至云端账号' : '临时保存' }}
              </span>
              <time class="modified-at" :datetime="item.updatedAt">
                {{ displayTime(item.updatedAt, modifiedDate) }}<small>{{ displayTime(item.updatedAt, modifiedTime) }}</small>
              </time>
              <div class="file-actions">
                <RouterLink class="edit-link" :to="{ path: '/resumes/editor', query: { id: item.id } }">编辑简历</RouterLink>
                <RouterLink :to="{ path: '/ai-tools', query: { resumeId: item.id } }">AI 优化</RouterLink>
                <RouterLink :to="{ path: '/resumes/versions', query: { id: item.id } }">历史版本</RouterLink>
                <button type="button" class="more-actions" :aria-label="`${item.name}的更多操作`"
                  :aria-controls="`${listId}-${item.id}`" :aria-expanded="openFile === item.id" @click="toggleActions(item.id)">
                  <span aria-hidden="true">···</span>
                </button>
              </div>
            </div>
            <div :id="`${listId}-${item.id}`" class="actions-drawer" :aria-hidden="openFile !== item.id" :inert="openFile !== item.id">
              <div class="drawer-clip">
                <div class="file-management">
                  <template v-if="deleteId === item.id">
                    <span class="delete-notice" role="alert">将删除这份简历及其全部历史版本。</span>
                    <button type="button" class="delete-action" :disabled="busy" @click="emit('remove', item)">确认删除</button>
                    <button type="button" :disabled="busy" @click="emit('cancelDelete')">取消</button>
                  </template>
                  <template v-else>
                    <button type="button" :disabled="busy" @click="emit('copy', item)">复制简历</button>
                    <button type="button" class="delete-action" :disabled="busy" @click="emit('remove', item)">删除简历</button>
                  </template>
                </div>
              </div>
            </div>
          </li>
        </ul>
      </div>
    </div>
  </section>
</template>

<style scoped>
.library-content {
  --ink: #152f4b;
  --muted: #4b637c;
  --accent: #1a51c8;
  --line: #d4e2f0;
  container-type: inline-size;
  padding: 19px clamp(17px, 1.7vw, 26px) 22px;
  border: 1px solid #ffffffe8;
  border-radius: 21px;
  background: linear-gradient(115deg, #ffffffdb, #f4f9ffcc);
  box-shadow: inset 0 1px 1px #fff, 0 6px 24px #547fba16;
  color: var(--ink);
}
.library-heading, .heading-copy, .heading-tools, .file-actions, .file-management { display: flex; align-items: center; }
.library-heading { justify-content: space-between; gap: 20px; margin-bottom: 16px; }
.heading-copy, .heading-tools { gap: 14px; }
.heading-copy h2 { margin: 0; font-size: 24px; line-height: 1.4; letter-spacing: -.04em; }
.result-count { color: var(--muted); font-size: 13px; font-variant-numeric: tabular-nums; }
.library-content button { font-family: inherit; }
.refresh-list, .file-management button { border: 0; background: transparent; color: var(--accent); font-size: 13px; padding: 6px 2px; }
.library-content :is(button, a):focus-visible { outline: 2px solid #3572d9; outline-offset: 2px; }
.library-content button:disabled { opacity: .62; cursor: default; }
.library-error { padding: 12px 16px; border: 1px solid #eacfc7; border-radius: 10px; background: #fff6f4; color: #8e3932; font-size: 14px; }
.library-empty, .library-wait, .file-index { border: 1px solid var(--line); border-radius: 15px; background: linear-gradient(115deg, #ffffffd4, #f7fbffc9); }
.library-empty, .library-wait { margin: 0; text-align: center; padding: 30px 20px; color: var(--muted); }
.library-empty h3 { margin: 8px 0 4px; font-size: 19px; color: var(--ink); }
.library-empty p, .library-wait { margin: 0; font-size: 14px; line-height: 1.65; }
.empty-action, .edit-link { border: 1px solid #bfd4ef; border-radius: 9px; background: #eef5ff; color: var(--accent); font-size: 13px; font-weight: 550; text-decoration: none; }
.empty-action { margin-top: 14px; padding: 8px 13px; }
.file-index { overflow: hidden; }
.file-grid { display: grid; grid-template-columns: minmax(180px, 2fr) minmax(116px, .85fr) minmax(116px, .8fr) 275px; gap: 16px; align-items: center; padding-inline: clamp(16px, 1.7vw, 26px); }
.library-columns { min-height: 38px; background: #eaf2fbc7; color: var(--muted); font-size: 12px; font-weight: 550; }
.actions-title { text-align: right; }
.file-list { padding: 0; margin: 0; list-style: none; }
.file-record { border-top: 1px solid var(--line); }
.file-record:hover { background: #f2f8ffa8; }
.file-record.expanded { background: #eaf3fdbd; }
.resume-file-row { min-height: 76px; padding-block: 13px; }
.file-title { display: flex; align-items: center; min-width: 0; gap: 13px; }
.document-tile { display: inline-grid; flex: none; place-items: center; width: 42px; height: 44px; border: 1px solid #c8dcef; border-radius: 10px; background: linear-gradient(145deg, #fff, #e4f0fe); box-shadow: inset 0 1px 1px #fff; }
.document-icon { position: relative; width: 17px; height: 21px; border: 1.3px solid #6c9ac9; border-radius: 3px; background: #fcfeff; }
.document-icon::before { content: ''; position: absolute; top: 6px; left: 3px; width: 9px; height: 1.4px; background: #6090c3; box-shadow: 0 4px #a0bad7, 0 8px #a0bad7; }
.resume-name { color: var(--ink); font-size: 16px; font-weight: 620; text-decoration: none; line-height: 1.5; overflow-wrap: anywhere; }
.storage-label, .modified-at { color: var(--muted); font-size: 13px; line-height: 1.55; }
.modified-at { font-variant-numeric: tabular-nums; }
.resume-file-row small { display: block; font-size: 12px; }
.file-actions, .file-management { justify-content: flex-end; gap: 15px; }
.file-actions a { color: var(--accent); font-size: 13px; white-space: nowrap; text-decoration: none; }
.edit-link { padding: 6px 11px; }
.more-actions { display: grid; place-items: center; width: 30px; height: 30px; padding: 0; border: 1px solid #c4d7eb; border-radius: 50%; color: #446486; background: #ffffffce; font-size: 19px; font-weight: 650; letter-spacing: .06em; line-height: 1; }
.more-actions[aria-expanded="true"] { border-color: #9cbde4; background: #ebf4ff; color: var(--accent); }
.refresh-list:hover:not(:disabled), .resume-name:hover, .file-actions a:not(.edit-link):hover, .file-management button:hover:not(:disabled) { color: var(--accent); text-decoration: underline; text-underline-offset: 3px; }
.edit-link:hover, .empty-action:hover, .more-actions:hover { background: #dfedff; }
.actions-drawer { display: grid; grid-template-rows: 0fr; transition: grid-template-rows 180ms ease; }
.file-record.expanded .actions-drawer { grid-template-rows: 1fr; }
.drawer-clip { min-height: 0; overflow: hidden; }
.file-management { min-height: 48px; margin-inline: clamp(16px, 1.7vw, 26px); padding-block: 7px; border-top: 1px solid #cfdfef; }
.file-management .delete-action, .file-management .delete-action:hover:not(:disabled), .delete-notice { color: #973a35; }
.delete-notice { margin-right: auto; font-size: 13px; }
/* The four desktop columns, gaps and padding need at least 767px. */
@container (max-width: 800px) {
  .library-columns { display: none; }
  .file-record:first-child { border-top: 0; }
  .resume-file-row { display: flex; flex-wrap: wrap; justify-content: space-between; gap: 10px 8px; padding: 14px 12px; }
  .file-title, .file-actions { flex: 0 0 100%; }
  .file-title { gap: 10px; }
  .file-title .document-tile { width: 36px; height: 38px; }
  .modified-at small { display: inline; margin-left: 5px; }
  .file-actions, .file-management { flex-wrap: wrap; gap: 8px; }
  .file-actions { justify-content: space-between; }
  .file-actions a { display: inline-flex; align-items: center; min-height: 38px; }
  .more-actions { width: 38px; height: 38px; }
  .delete-notice { flex-basis: 100%; }
}
@container (max-width: 560px) {
  .library-heading { flex-direction: column; align-items: stretch; gap: 12px; }
  .heading-copy { flex-wrap: wrap; gap: 6px 12px; }
  .heading-copy h2 { font-size: 21px; }
  .refresh-list { flex: none; }
}
@media (prefers-reduced-motion: reduce) { .actions-drawer { transition: none; } }
</style>
