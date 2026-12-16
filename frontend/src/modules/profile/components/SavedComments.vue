<script setup lang="ts">
import { ref } from 'vue'
import { forum, type ForumComment } from '../api/forum'
const rows = ref<ForumComment[]>([])
const page = ref(0)
const busy = ref(false)
const error = ref('')
async function load(index: number, remove?: ForumComment) {
  if (busy.value) return
  busy.value = true
  error.value = ''
  try {
    if (remove) await forum.reactComment(remove, 'save', false)
    let result = await forum.savedComments(index)
    if (!result.length && index > 0) result = await forum.savedComments(--index)
    rows.value = result
    page.value = index
  } catch { error.value = '未能更新收藏，请刷新重试。' }
  finally { busy.value = false }
}
function toggle(event: Event) {
  if ((event.target as HTMLDetailsElement).open) void load(0)
}
</script>
<template>
  <details @toggle="toggle">
    <summary>收藏的评论</summary>
    <p v-if="error" role="alert">{{ error }}</p>
    <p v-else-if="busy">正在加载…</p>
    <p v-else-if="!rows.length">在评论下点「收藏」，就能在这里回看。</p>
    <article v-for="item in rows.slice(0, 10)" :key="item.id">
      <RouterLink :to="{path:'/community', query:{post:item.postId, focus:item.id}}">
        <strong>{{ item.author }}</strong> · {{ item.postTitle }} ↗
        <p>{{ item.body }}</p>
      </RouterLink>
      <button :disabled="busy" @click="load(page, item)">取消收藏</button>
    </article>
    <button v-if="page" :disabled="busy" @click="load(page-1)">上一页</button>
    <button :disabled="busy" @click="load(page)">刷新收藏</button>
    <button v-if="rows.length > 10" :disabled="busy" @click="load(page+1)">下一页</button>
  </details>
</template>
<style scoped>
details { background: #ffffffca; border-radius: 16px; padding: 14px 18px; margin-bottom: 14px; }
summary { cursor:pointer; font-weight:600; }
article { padding: 14px 0; border-bottom: 1px solid #dae5f0; }
a { color: #2256ae; text-decoration:none; }
p { white-space:pre-wrap; color:#314e68; margin: 8px 0; }
button { background:transparent; border:none; color:#2459ae; padding:8px; cursor:pointer; }
</style>
