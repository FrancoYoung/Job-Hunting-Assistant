<script setup lang="ts">
import { ref } from 'vue'
import { forum, type Activity, type Report } from '../api/forum'
defineProps<{ admin: boolean }>()
defineEmits<{ mine: [] }>()
const activity = ref<Activity>()
const reports = ref<Report[]>()
const busy = ref(false)
const error = ref('')
async function run(review: boolean, item?: Report, remove = false) {
  if (busy.value) return
  if (remove && !window.confirm(item?.commentId ? '删除被举报的评论？' : '确定删除整篇帖子和所有评论？')) return
  busy.value = true
  error.value = ''
  try {
    if (item) {
      if (remove) await forum.remove(item.postId, item.commentId ?? undefined)
      else await forum.dismiss(item.id)
    }
    if (review) reports.value = await forum.reports()
    else activity.value = await forum.activity()
  } catch (cause) { error.value = cause instanceof Error ? cause.message : '加载失败，请刷新重试。' }
  finally { busy.value = false }
}
function toggle(event: Event, review: boolean) {
  if ((event.target as HTMLDetailsElement).open) void run(review)
}
</script>
<template>
  <details @toggle="toggle($event, false)">
    <summary>我的社区主页</summary>
    <div class="row">
      <button :disabled="busy" @click="$emit('mine')">查看我的帖子 ↓</button>
      <button :disabled="busy" @click="run(false)">刷新统计</button>
    </div>
    <template v-if="activity">
      <div class="stats">
        <span><strong>{{ activity.posts }}</strong>发布帖子</span>
        <span><strong>{{ activity.comments }}</strong>参与评论</span>
        <span><strong>{{ activity.receivedLikes }}</strong>收到的赞</span>
      </div>
      <h3>最近的评论</h3>
      <p v-if="!activity.recent.length">还没有评论，去「等你来答」看看吧。</p>
      <RouterLink v-for="item in activity.recent" :key="item.id"
        :to="{path:'/community', query:{post:item.postId, focus:item.id}}">
        <small>{{ new Date(item.createdAt).toLocaleDateString() }} · {{ item.postTitle }} ↗</small>
        <p>{{ item.body }}</p>
      </RouterLink>
    </template>
  </details>
  <details v-if="admin" @toggle="toggle($event, true)">
    <summary>举报审核</summary>
    <div class="row"><small>优先展示最早的 30 条待处理举报</small><button :disabled="busy" @click="run(true)">刷新队列</button></div>
    <p v-if="reports?.length === 0">暂无待处理举报。</p>
    <article v-for="item in reports" :key="item.id">
      <strong>{{ item.commentId ? '评论' : '帖子' }} · {{ item.title }}</strong>
      <small>{{ new Date(item.createdAt).toLocaleString() }}</small>
      <p>{{ item.body }}</p>
      <p>举报原因 · {{ item.reason }}</p>
      <div class="row">
        <RouterLink :to="{path:'/community',query:{post:item.postId,focus:item.commentId || undefined}}">查看上下文</RouterLink>
        <button :disabled="busy" @click="run(true,item)">驳回举报</button>
        <button class="remove" :disabled="busy" @click="run(true,item,true)">删除{{ item.commentId ? '评论' : '整帖' }}</button>
      </div>
    </article>
  </details>
  <p v-if="busy" role="status">正在更新…</p>
  <p v-if="error" role="alert">{{ error }}</p>
</template>
<style scoped>
details { padding:14px 18px; border-radius:16px; background:#ffffffcf; margin-bottom:14px; }
summary { cursor:pointer; font-weight:600; }
.row,.stats { display:flex; align-items:center; justify-content:space-between; gap:8px; margin:12px 0; flex-wrap:wrap; }
.stats { background:#edf5ff; color:#405c80; text-align:center; padding:16px; border-radius:12px; font-size:13px; }
.stats span { flex:1; }
.stats strong { display:block; font-size:24px; color:#2456a3; }
article,details>a { display:block; border-top:1px solid #d9e5f1; padding:12px 0; }
small { display:block; color:#516882; }
p { white-space:pre-wrap; margin:6px 0; max-height:12em; overflow:auto; }
button,a { font:inherit; font-size:14px; background:none; color:#2153a6; cursor:pointer; border:none; text-decoration:none; }
.remove,[role=alert] { color:#a82d2d; }
</style>
