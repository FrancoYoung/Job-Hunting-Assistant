<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { forum, type Notice } from '../api/forum'
const props = defineProps<{ owner: string }>()
const notices = ref<Notice[]>([])
const seen = ref<string[]>([])
const failed = ref(false)
const localOnly = ref(false)
const loading = ref(false)
const retry = ref(0)
const unread = computed(() => notices.value.filter(n => !seen.value.includes(n.id)))
const key = () => 'community.read.' + props.owner
watch([() => props.owner, retry], async ([owner], _, cleanup) => {
  let active = true
  cleanup(() => { active = false })
  notices.value = []
  if (!owner) return
  loading.value = true
  failed.value = false
  try {
    const items = await forum.inbox()
    if (!active) return
    notices.value = items
    try {
      const ids = JSON.parse(localStorage.getItem(key()) || '[]')
      if (Array.isArray(ids)) seen.value = ids
    } catch { localOnly.value = true }
  } catch { if (active) failed.value = true }
  finally { if (active) loading.value = false }
}, { immediate: true })
function mark(id?: string) {
  seen.value = notices.value.filter(n => !id || n.id === id || seen.value.includes(n.id)).map(n => n.id)
  try { localStorage.setItem(key(), JSON.stringify(seen.value)) }
  catch { localOnly.value = true }
}
</script>
<template>
  <details>
    <summary>互动消息 <b v-if="unread.length">{{ unread.length }} 未读</b><span v-if="failed"> · 加载失败</span></summary>
    <div class="controls">
      <small>{{ localOnly ? '已读状态仅在当前页面有效' : '最近 30 条评论和回复，已读状态保存在本机' }}</small>
      <button :disabled="loading" @click="retry++">刷新消息</button>
      <button :disabled="!unread.length" @click="mark()">全部已读</button>
    </div>
    <p v-if="loading">正在加载消息…</p>
    <p v-else-if="!failed && !notices.length">收到的评论和回复会出现在这里。</p>
    <div class="list">
      <RouterLink v-for="item in notices" :key="item.id" :to="{ path: '/community', query: { post: item.postId, focus: item.id } }" @click="mark(item.id)">
        <strong><b v-if="!seen.includes(item.id)">未读</b> {{ item.author }} {{ item.directReply ? '回复了你' : '评论了你的帖子' }}</strong>
        <span>{{ item.excerpt }}</span>
        <small>《{{ item.title }}》 · {{ new Date(item.createdAt).toLocaleString('zh-CN') }}</small>
      </RouterLink>
    </div>
  </details>
</template>
<style scoped>
details { padding: 14px 18px; background: #ffffffcb; border-radius: 16px; margin-bottom: 14px; }
summary { cursor: pointer; font-weight: 600; }
b { color: #a83825; background: #ffeae6; border-radius: 10px; padding: 3px 8px; font-size: 12px; }
.controls { display:flex; align-items:center; flex-wrap:wrap; gap: 8px; margin: 12px 0; }
small { color: #506881; margin-right: auto; }
button { background: transparent; color: #2159b9; border: none; cursor: pointer; }
button:disabled { opacity: .5; }
.list { max-height: 350px; overflow: auto; }
a { display:grid; gap:6px; color: #243d56; text-decoration:none; border-top:1px solid #dce6f2; padding: 14px 4px; overflow-wrap:anywhere; }
a:hover { background: #edf5ff; }
</style>
