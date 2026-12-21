<script setup lang="ts">
import type { ForumComment } from '../api/forum'

defineProps<{
  reply?: Pick<ForumComment, 'author' | 'body'>
  focused: boolean
}>()
const message = defineModel<string>({ required: true })
defineEmits<{ submit: []; cancel: [] }>()
</script>

<template>
  <form class="comment-editor" @submit.prevent="$emit('submit')">
    <div v-if="reply" class="target">
      <span>回复 {{ reply.author }} · {{ reply.body.slice(0, 40) }}</span>
      <button type="button" @click="$emit('cancel')">取消回复</button>
    </div>
    <textarea v-model="message" rows="3" maxlength="1000" required aria-label="评论内容"
      :placeholder="reply ? '写下你的回复…' : '写下你的建议或追问…'" />
    <div>
      <small>登录用户可见 · {{ message.length }} / 1000</small>
      <button class="submit" :disabled="!message.trim()">{{ reply ? '发布回复' : focused ? '评论原帖' : '发表评论' }}</button>
    </div>
  </form>
</template>

<style scoped>
form { display: grid; gap: 8px; margin: 14px 0; }
div { display: flex; align-items: center; justify-content: space-between; gap: 8px; flex-wrap: wrap; }
textarea {
  box-sizing: border-box; font: inherit; width: 100%; resize: vertical; padding: 12px; line-height: 1.65;
  border-radius: 10px; background: #f8fafe; color: var(--forum-ink); border: 1px solid #dbe4ef;
}
textarea:focus { outline: 2px solid #bed5ff; background: white; }
small, .target { font-size: 13px; color: var(--forum-muted); }
button { background: none; border: none; font-size: 14px; color: var(--forum-accent); padding: 8px 0; }
.submit { padding: 8px 16px; border-radius: 8px; color: white; background: var(--forum-accent); }
</style>
