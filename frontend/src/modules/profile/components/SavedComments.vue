<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { forum, type ForumComment } from '../api/forum'
import ForumAvatar from './ForumAvatar.vue'
import ForumIcon from './ForumIcon.vue'

const rows = ref<ForumComment[]>([])
const page = ref(0)
const busy = ref(false)
const error = ref('')

async function load(index: number, remove?: ForumComment) {
  if (busy.value) return
  busy.value = true
  error.value = ''
  try {
    if (remove) {
      await forum.reactComment(remove, 'save', false)
      rows.value = rows.value.filter(item => item.id !== remove.id)
    }
    let result = await forum.savedComments(index)
    if (!result.length && index > 0) result = await forum.savedComments(--index)
    rows.value = result
    page.value = index
  } catch { error.value = '未能更新收藏，请刷新重试。' }
  finally { busy.value = false }
}

onMounted(() => load(0))
</script>

<template>
  <div class="saved-comments">
    <div class="controls">
      <small>按收藏时间从新到旧排列</small>
      <button type="button" :disabled="busy" @click="load(page)"><ForumIcon name="refresh" />刷新收藏</button>
    </div>
    <p v-if="error" role="alert">{{ error }}</p>
    <p v-else-if="busy" role="status">正在加载…</p>
    <p v-else-if="!rows.length" class="empty"><ForumIcon name="bookmark" />在评论下点「收藏」，就能在这里回看。</p>
    <article v-for="item in rows.slice(0, 10)" :key="item.id">
      <RouterLink :to="{ path: '/community', query: { post: item.postId, focus: item.id } }">
        <ForumAvatar :author="item.author" />
        <div><strong>{{ item.author }}</strong> <small>· {{ new Date(item.createdAt).toLocaleDateString('zh-CN') }}</small></div>
        <p>{{ item.body }}</p>
        <small>《{{ item.postTitle }}》</small>
      </RouterLink>
      <button type="button" :disabled="busy" @click="load(page, item)">取消收藏</button>
    </article>
    <nav v-if="page || rows.length > 10" aria-label="收藏评论翻页">
      <button type="button" :disabled="busy || !page" @click="load(page - 1)">上一页</button>
      <small>第 {{ page + 1 }} 页</small>
      <button type="button" :disabled="busy || rows.length <= 10" @click="load(page + 1)">下一页</button>
    </nav>
  </div>
</template>

<style scoped>
.saved-comments { color: var(--forum-muted); font-size: 14px; overflow-wrap: anywhere; }
.controls, nav { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.controls { margin-bottom: 12px; justify-content: space-between; }
nav { justify-content: center; padding-top: 12px; border-top: 1px solid var(--forum-line); }
article { display: grid; grid-template-columns: minmax(0, 1fr) auto; align-items: start; gap: 12px; padding: 17px 4px; border-top: 1px solid var(--forum-line); }
a { display: grid; grid-template-columns: auto minmax(0, 1fr); column-gap: 12px; color: var(--forum-ink); text-decoration: none; }
.forum-avatar { width: 34px; height: 34px; grid-row: 1 / 4; }
a:hover small:last-child { color: var(--forum-accent); }
small { font-size: 13px; color: var(--forum-muted); }
p { white-space: pre-wrap; margin: 7px 0; }
button { display: inline-flex; align-items: center; gap: 5px; font-size: 13px; color: var(--forum-accent); padding: 7px 9px; background: transparent; border: none; border-radius: 7px; }
button svg { width: 15px; height: 15px; }
button:enabled:hover { background: #f6f9ff; }
.empty { text-align: center; padding: 36px 0; }
.empty svg { display: block; width: 28px; height: 28px; margin: 0 auto 12px; color: #879eb9; }
[role=alert] { color: #a82d2d; }
@media (max-width: 540px) {
  article { grid-template-columns: 1fr; gap: 4px; }
  article button { justify-self: end; }
}
</style>
