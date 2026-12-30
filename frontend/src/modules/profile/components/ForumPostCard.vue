<script setup lang="ts">
import { computed } from 'vue'
import type { RouteLocationRaw } from 'vue-router'
import type { Post } from '../api/forum'
import ForumAvatar from './ForumAvatar.vue'
import ForumIcon from './ForumIcon.vue'

const props = defineProps<{ post: Post; to?: RouteLocationRaw }>()
defineEmits<{ react: [post: Post, kind: 'like' | 'save'] }>()
const time = computed(() => new Date(props.post.createdAt))
const timestamp = computed(() => time.value.toLocaleString('zh-CN', { dateStyle: 'medium', timeStyle: 'short' }))
const shortTime = computed(() => {
  const elapsed = Math.floor((Date.now() - time.value.getTime()) / 60000)
  if (elapsed < 1) return '刚刚'
  if (elapsed < 60) return elapsed + ' 分钟前'
  if (elapsed < 1440) return Math.floor(elapsed / 60) + ' 小时前'
  return timestamp.value
})
</script>

<template>
  <article class="post-card" :class="{ preview: to }">
    <header>
      <ForumAvatar :author="post.author" />
      <div class="byline">
        <strong>{{ post.author }}</strong>
        <time :datetime="time.toISOString()" :title="timestamp">{{ to ? shortTime : timestamp }}</time>
      </div>
      <span class="category" :data-category="post.category">{{ post.category }}</span>
    </header>
    <h2 v-if="to"><RouterLink :to="to">{{ post.title }}</RouterLink></h2>
    <h2 v-else>{{ post.title }}</h2>
    <p>{{ post.body }}</p>
    <footer>
      <button type="button" :aria-label="post.liked ? '取消点赞' : '点赞'" :aria-pressed="post.liked"
        @click="$emit('react', post, 'like')">
        <ForumIcon name="like" :filled="post.liked" />{{ post.likes || '点赞' }}
      </button>
      <RouterLink v-if="to" :to="to" :class="{ pending: !post.count }" :aria-label="post.count + ' 条评论'">
        <ForumIcon name="reply" />{{ post.count || '待回复' }}
      </RouterLink>
      <slot />
      <button type="button" class="save" :aria-label="post.saved ? '取消收藏' : '收藏帖子'" :aria-pressed="post.saved"
        @click="$emit('react', post, 'save')">
        <ForumIcon name="bookmark" :filled="post.saved" />{{ post.saved ? '已收藏' : '收藏' }}
      </button>
    </footer>
  </article>
</template>

<style scoped>
.post-card {
  position: relative; min-width: 0; padding: 22px 26px 15px;
  border: 1px solid var(--forum-line); border-radius: 15px; background: white;
  box-shadow: 0 2px 5px #233b5d03; overflow-wrap: anywhere;
}
.preview { transition: border-color .16s, box-shadow .16s; }
.preview:hover, .preview:focus-within { border-color: #c9d8ee; box-shadow: 0 4px 14px #26497608; }
header, footer, .category, footer a, footer button { display: flex; align-items: center; }
header { gap: 11px; }
.byline { display: grid; gap: 2px; min-width: 0; }
.byline strong { font-size: 14px; font-weight: 600; }
time { font-size: 12px; color: var(--forum-muted); }
.category { flex: none; margin-left: auto; gap: 7px; font-size: 13px; font-weight: 500; color: var(--forum-accent); }
.category[data-category="简历交流"] { color: #7850b0; }
.category[data-category="面试经验"] { color: #087765; }
.category[data-category="求职问答"] { color: #a2591c; }
.category::before { content: ''; width: 6px; height: 6px; border-radius: 2px; background: currentColor; }
h2 { font-size: 23px; line-height: 1.45; margin: 16px 0 8px; font-weight: 650; }
.preview h2 { font-size: 18px; margin: 13px 0 6px; }
a { color: inherit; text-decoration: none; }
h2 a::after { content: ''; position: absolute; inset: 0; border-radius: 15px; }
h2 a:hover, h2 a:focus-visible { color: var(--forum-accent); }
p { color: #33435a; font-size: 15px; line-height: 1.85; white-space: pre-wrap; margin: 0; }
.preview p { color: #536278; line-height: 1.75; white-space: normal; display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; }
footer { gap: 8px 22px; margin-top: 12px; color: var(--forum-muted); font-size: 14px; flex-wrap: wrap; }
footer button, footer a { position: relative; min-height: 34px; gap: 6px; font-size: inherit; font-variant-numeric: tabular-nums; }
footer button { background: none; border: none; color: inherit; padding: 0; }
footer a:hover, footer button:hover, footer button[aria-pressed=true] { color: var(--forum-accent); }
.pending { color: #13735f; }
.save { margin-left: auto; }
@media (max-width: 640px) {
  .post-card { padding: 16px 16px 9px; border-radius: 12px; }
  .forum-avatar { width: 34px; height: 34px; }
  .preview h2 { font-size: 17px; }
  h2 { font-size: 20px; }
  .preview p { font-size: 14px; -webkit-line-clamp: 3; }
  footer { gap: 4px 16px; margin-top: 8px; font-size: 13px; }
  footer button, footer a { min-height: 40px; }
}
</style>
