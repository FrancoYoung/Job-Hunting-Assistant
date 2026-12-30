<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { forum, type Activity, type Report } from '../api/forum'
import ForumIcon from './ForumIcon.vue'

const props = defineProps<{ admin: boolean; review: boolean }>()
defineEmits<{ mine: [] }>()
const activity = ref<Activity>()
const reports = ref<Report[]>()
const busy = ref(false)
const error = ref('')

async function run(item?: Report, remove = false) {
  if (busy.value || (props.review && !props.admin) || (item && !props.review)) return
  if (remove && !window.confirm(item?.commentId ? '删除被举报的评论？' : '确定删除整篇帖子和所有评论？')) return
  busy.value = true
  error.value = ''
  try {
    if (item) {
      if (remove) await forum.remove(item.postId, item.commentId ?? undefined)
      else await forum.dismiss(item.id)
      reports.value = undefined
    }
    if (props.review && props.admin) reports.value = await forum.reports()
    else activity.value = await forum.activity()
  } catch (cause) { error.value = cause instanceof Error ? cause.message : '加载失败，请刷新重试。' }
  finally { busy.value = false }
}

onMounted(() => run())
</script>

<template>
  <div class="community-center">
    <template v-if="!review">
      <div class="row">
        <button type="button" @click="$emit('mine')">查看我的帖子</button>
        <button type="button" :disabled="busy" @click="run()"><ForumIcon name="refresh" />刷新统计</button>
      </div>
      <div v-if="activity" class="stats">
        <span><strong>{{ activity.posts }}</strong>发布帖子</span>
        <span><strong>{{ activity.comments }}</strong>参与评论</span>
        <span><strong>{{ activity.receivedLikes }}</strong>收到的赞</span>
      </div>
    </template>
    <div v-else-if="admin" class="row">
      <small>按提交时间显示最早的 30 条待处理举报</small>
      <button type="button" :disabled="busy" @click="run()"><ForumIcon name="refresh" />刷新队列</button>
    </div>
    <p v-else role="alert">仅管理员可以审核举报。</p>
    <p v-if="busy" role="status">正在更新…</p>
    <p v-if="error" role="alert">{{ error }}</p>
    <template v-if="!review && activity">
      <h3>最近的评论</h3>
      <p v-if="!activity.recent.length && !error" class="empty">还没有评论，去「等你来答」看看吧。</p>
      <RouterLink v-for="item in activity.recent" :key="item.id" class="recent"
        :to="{ path: '/community', query: { post: item.postId, focus: item.id } }">
        <small>{{ new Date(item.createdAt).toLocaleDateString('zh-CN') }} · {{ item.postTitle }}</small>
        <p>{{ item.body }}</p>
      </RouterLink>
    </template>
    <template v-if="review && admin">
      <p v-if="reports?.length === 0 && !error && !busy" class="empty">暂无待处理举报。</p>
      <article v-for="item in reports" :key="item.id">
        <strong>{{ item.commentId ? '评论' : '帖子' }} · {{ item.title }}</strong>
        <small>{{ new Date(item.createdAt).toLocaleString('zh-CN') }}</small>
        <p>{{ item.body }}</p>
        <p class="reason">举报原因 · {{ item.reason }}</p>
        <div class="row">
          <RouterLink :to="{ path: '/community', query: { post: item.postId, focus: item.commentId || undefined } }">查看上下文</RouterLink>
          <button type="button" :disabled="busy" @click="run(item)">驳回举报</button>
          <button type="button" class="remove" :disabled="busy" @click="run(item, true)">删除{{ item.commentId ? '评论' : '整帖' }}</button>
        </div>
      </article>
    </template>
  </div>
</template>

<style scoped>
.community-center { color: var(--forum-ink); overflow-wrap: anywhere; font-size: 14px; }
.row { display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: 6px 10px; margin-bottom: 12px; }
.stats { background: #f5f8fe; border-radius: 10px; padding: 18px 0; display: grid; grid-template-columns: repeat(3, 1fr); }
.stats span { text-align: center; color: var(--forum-muted); font-size: 13px; }
.stats span + span { border-left: 1px solid #dce4f1; }
.stats strong { display: block; color: var(--forum-ink); font-size: 24px; line-height: 1.35; margin-bottom: 3px; font-variant-numeric: tabular-nums; }
h3 { font-size: 16px; margin: 26px 0 12px; }
article, .recent { display: block; border-top: 1px solid var(--forum-line); padding: 16px 4px; }
small { display: block; color: var(--forum-muted); font-size: 13px; }
article small { margin-top: 5px; }
article .row { margin: 10px 0 0; }
article a { margin-right: auto; }
p { white-space: pre-wrap; margin: 8px 0 0; }
.recent p { color: var(--forum-ink); display: -webkit-box; -webkit-line-clamp: 3; -webkit-box-orient: vertical; overflow: hidden; }
.reason { background: #fff6ed; border-radius: 8px; padding: 6px 10px; color: #8f4918; }
button, a { color: var(--forum-accent); text-decoration: none; }
button { display: inline-flex; align-items: center; gap: 5px; font-size: 13px; padding: 8px; border: none; border-radius: 7px; background: transparent; }
button svg { width: 15px; height: 15px; }
button:enabled:hover, .recent:hover { background: #f6f9ff; }
.empty, [role=status] { color: var(--forum-muted); }
.empty { text-align: center; padding: 36px 0; }
.remove, [role=alert] { color: #a82d2d; }
</style>
