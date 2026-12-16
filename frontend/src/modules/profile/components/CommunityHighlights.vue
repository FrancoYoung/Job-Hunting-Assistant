<script setup lang="ts">
import { ref, watch } from 'vue'
import { useAccountSession } from '@/modules/account'
import { categories, forum, type Post } from '../api/forum'

const { isAuthenticated, epoch } = useAccountSession()
const posts = ref<Post[]>([])
const state = ref<'loading' | 'ready' | 'failed'>('loading')
const retry = ref(0)
watch([isAuthenticated, epoch, retry], async ([signedIn], _, onCleanup) => {
  let active = true
  onCleanup(() => { active = false })
  posts.value = []
  if (!signedIn) return
  state.value = 'loading'
  try {
    const data = await forum.list('', '', 0, 'hot')
    if (!active) return
    posts.value = data.slice(0, 3)
    state.value = 'ready'
  } catch {
    if (active) state.value = 'failed'
  }
}, { immediate: true })
</script>

<template>
  <section class="market-list market-frame highlights" aria-labelledby="community-title">
    <header class="market-list-head">
      <h2 id="community-title">{{ posts.length ? '热门讨论' : '求职社区' }}</h2>
      <RouterLink to="/community">全部讨论 →</RouterLink>
    </header>
    <div v-if="isAuthenticated && posts.length" class="market-jobs">
      <RouterLink v-for="(post, index) in posts" :key="post.id" class="topic glass-surface"
        :to="{ path: '/community', query: { post: post.id } }">
        <span><b>0{{ index + 1 }}</b> {{ post.category }}</span>
        <h3>{{ post.title }}</h3>
        <small>{{ post.count }} 条评论　{{ post.likes }} 人点赞</small>
      </RouterLink>
    </div>
    <div v-else class="welcome glass-surface">
      <p v-if="!isAuthenticated">登录后，和大家聊聊简历、面试和实习机会。</p>
      <p v-else-if="state === 'loading'" role="status">正在读取热门讨论…</p>
      <p v-else-if="state === 'failed'" role="alert">暂时无法读取讨论。<button @click="retry++">重试</button></p>
      <p v-else>还没有讨论，选个话题发起第一帖吧。</p>
      <nav aria-label="社区话题">
        <RouterLink v-for="category in categories" :key="category"
          :to="{ path: '/community', query: { category } }">{{ category }} ↗</RouterLink>
      </nav>
    </div>
  </section>
</template>

<style scoped>
.highlights { padding-top: 4px; padding-bottom: 52px; }
.topic, .welcome { padding: 22px; border-radius: 18px; }
.topic { display: grid; gap: 12px; grid-template-rows: auto 1fr auto; }
.topic:hover, .welcome a:hover { background: white; }
.topic b { font-size: 19px; color: #275cca; margin-right: 10px; }
.topic h3 { display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; overflow-wrap: anywhere; color: #142f4b; font-size: 18px; }
.topic small, .topic span { color: #47647f; font-size: 14px; }
.welcome, nav { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; justify-content: space-between; }
.welcome a, button { border: 0; background: #e6efff; color: #214ca9; font-size: 14px; border-radius: 12px; padding: 9px 13px; cursor: pointer; }
</style>
