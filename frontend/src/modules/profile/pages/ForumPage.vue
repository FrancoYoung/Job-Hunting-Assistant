<script setup lang="ts">
import CommunityCenter from '../components/CommunityCenter.vue'
import SavedComments from '../components/SavedComments.vue'
import ForumInbox from '../components/ForumInbox.vue'
import { computed, nextTick, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAccountSession } from '@/modules/account'
import { categories, forum, type Feed, type ForumComment, type Post, type Thread } from '../api/forum'

const route = useRoute()
const router = useRouter()
const { epoch, user } = useAccountSession()
const topic = computed(() => typeof route.query.post === 'string' ? route.query.post : '')
const focus = computed(() => typeof route.query.focus === 'string' ? route.query.focus : '')
const posts = ref<Post[]>([])
const thread = ref<Thread>()
const search = ref('')
const query = ref('')
const category = ref<string>(categories.find(item => item === route.query.category) ?? '')
const feeds: Record<Feed, string> = { latest: '最新发布', hot: '热门讨论', unanswered: '等你来答', mine: '我的帖子', saved: '我的收藏' }
const feed = ref<Feed>('latest')
const copied = ref(false)
const listPage = ref(0)
const commentPage = ref(0)
const composing = ref(false)
const blank = () => ({ category: category.value || '求职问答', title: '', body: '' })
const draft = ref(blank())
const message = ref('')
const replying = ref<Pick<ForumComment, 'id' | 'author' | 'body'>>()
const draftWarning = ref('')
const draftKey = (id: string) => JSON.stringify(['community-draft', user.value?.userId, id])
function storeDraft(id: string, data: unknown) {
  if (!user.value) return
  try {
    if (data) sessionStorage.setItem(draftKey(id), JSON.stringify(data))
    else sessionStorage.removeItem(draftKey(id))
  } catch { draftWarning.value = '浏览器无法保存草稿，请在离开前复制内容。' }
}
function readDraft(id: string) {
  if (!user.value) return null
  try { return JSON.parse(sessionStorage.getItem(draftKey(id)) || 'null') }
  catch { return null }
}
let restoring = false
watch(draft, value => {
  if (!restoring) storeDraft('', value.title || value.body ? value : null)
}, { deep: true, flush: 'sync' })
watch([message, replying], () => {
  if (!restoring && topic.value) storeDraft(topic.value, message.value ? {
    body: message.value, reply: replying.value && { id: replying.value.id, author: replying.value.author, body: replying.value.body.slice(0, 40) }
  } : null)
}, { flush: 'sync' })
const editor = ref<HTMLTextAreaElement>()
const loading = ref(false)
const sending = ref(false)
const error = ref('')
const date = (time: number) => new Date(time).toLocaleString('zh-CN', { dateStyle: 'medium', timeStyle: 'short' })
const location = (post?: string) => ({ path: '/community', query: { category: category.value || undefined, post } })
let generation = 0

async function load() {
  const token = ++generation
  loading.value = true
  error.value = ''
  try {
    if (topic.value) {
      if (!/^[\da-f]{8}-(?:[\da-f]{4}-){3}[\da-f]{12}$/i.test(topic.value)) throw new Error('帖子地址无效。')
      const result = await forum.thread(topic.value, commentPage.value, focus.value)
      if (token === generation) {
        thread.value = result
        if (focus.value || commentPage.value) {
          await nextTick()
          if (token === generation) document.querySelector('.forum .discussion')?.scrollIntoView({block:'start'})
        }
      }
    } else {
      const result = await forum.list(category.value, query.value, listPage.value, feed.value)
      if (token === generation) posts.value = result
    }
  } catch (cause) {
    if (token === generation) error.value = cause instanceof Error ? cause.message : '加载失败，请重试。'
  } finally {
    if (token === generation) loading.value = false
  }
}
watch(epoch, () => {
  restoring = true
  draft.value = blank()
  restoring = false
  composing.value = false
  posts.value = []
  sending.value = false
})
watch([topic, focus, epoch], () => {
  copied.value = false
  thread.value = undefined
  restoring = true
  message.value = ''
  replying.value = undefined
  const saved = readDraft(topic.value)
  if (typeof saved?.body === 'string') {
    if (!topic.value && typeof saved.title === 'string' && categories.includes(saved.category)) {
      draft.value = saved
      composing.value = true
    } else if (topic.value) {
      message.value = saved.body
      if (typeof saved.reply?.id === 'string' && typeof saved.reply.body === 'string') replying.value = saved.reply
    }
  }
  restoring = false
  commentPage.value = 0
  void load()
}, { immediate: true })

function switchFeed(value: Feed) {
  feed.value = value
  filter(category.value)
}
async function react(post: Post | ForumComment, kind: 'like' | 'save') {
  if (sending.value || loading.value) return
  const token = generation
  const account = epoch.value
  const enabled = !(kind === 'like' ? post.liked : post.saved)
  sending.value = true
  error.value = ''
  try {
    if ('postId' in post) await forum.reactComment(post, kind, enabled)
    else await forum.react(post.id, kind, enabled)
    if (generation !== token) return
    if (kind === 'like') {
      post.liked = enabled
      post.likes += enabled ? 1 : -1
    } else post.saved = enabled
  } catch (cause) {
    if (generation === token) error.value = cause instanceof Error ? cause.message : '操作失败，请重试。'
  } finally {
    if (account === epoch.value) sending.value = false
  }
}
async function report(commentId?: string) {
  const reason = window.prompt('请说明举报原因，例如广告、骚扰或泄露隐私（最多 200 字）')
  if (!reason?.trim()) return
  if (reason.length > 200) { window.alert('原因不能超过 200 字。'); return }
  const account = epoch.value
  sending.value = true
  try {
    await forum.report(topic.value, commentId, reason.trim())
    if (account === epoch.value) window.alert('已提交管理员审核。')
  } catch (cause) {
    if (account === epoch.value) window.alert(cause instanceof Error ? cause.message : '提交失败，请重试。')
  } finally { if (account === epoch.value) sending.value = false }
}
async function copyLink() {
  try {
    await navigator.clipboard.writeText(window.location.href)
    copied.value = true
  } catch {
    error.value = '浏览器无法复制，请从地址栏复制帖子链接。'
  }
}
function filter(value: string) {
  if (!draft.value.title && !draft.value.body) draft.value.category = value || '求职问答'
  category.value = value
  if (route.query.category !== (value || undefined)) void router.replace(location())
  query.value = search.value.trim()
  listPage.value = 0
  void load()
}
function turn(delta: number) {
  const page = topic.value ? commentPage : listPage
  page.value += delta
  void load()
}
function reply(item: ForumComment) {
  replying.value = item
  editor.value?.focus()
}
async function submit(action: 'post' | 'comment' | 'delete', commentId?: string) {
  if (sending.value || loading.value) return
  if (action === 'delete' && !window.confirm(commentId ? '确定删除这条评论？' : '确认删除帖子和全部评论？删除后无法恢复。')) return
  const token = generation
  const account = epoch.value
  sending.value = true
  error.value = ''
  try {
    if (action === 'post') {
      const id = await forum.publish(draft.value)
      if (account !== epoch.value) return
      draft.value = blank()
      composing.value = false
      listPage.value = 0
      if (generation === token) await router.push(location(id))
    } else if (action === 'comment') {
      const replyId = replying.value?.id
      await forum.comment(topic.value, message.value, replyId)
      if (generation !== token) return
      message.value = ''
      replying.value = undefined
      commentPage.value = 0
      if (focus.value && !replyId) await router.replace(location(topic.value))
      else await load()
    } else {
      await forum.remove(topic.value, commentId)
      if (generation !== token) return
      if (!commentId) {
        listPage.value = 0
        await router.replace(location())
      } else {
        if (replying.value?.id === commentId) replying.value = undefined
        if (focus.value && (focus.value === commentId || thread.value?.groups[0]?.root.id === commentId)) {
          await router.replace(location(topic.value))
          return
        }
        if (commentPage.value) commentPage.value = 0
        await load()
      }
    }
  } catch (cause) {
    if (token === generation) error.value = cause instanceof Error ? cause.message : '操作失败，请重试。'
  } finally {
    if (account === epoch.value) sending.value = false
  }
}
</script>

<template>
  <section class="forum" aria-label="求职社区">
    <RouterLink v-if="topic" :to="location()">← 返回讨论列表</RouterLink>
    <header v-if="!topic" class="row banner">
      <div><h1>求职社区</h1><p>聊聊简历怎么写、面试怎么答，也分享你的求职经验。</p></div>
      <button class="primary" :disabled="sending" @click="composing = !composing">{{ composing ? '收起编辑' : '＋ 发起讨论' }}</button>
    </header>
    <ForumInbox v-if="!topic && user" :key="user.userId" :owner="user.userId" />
    <CommunityCenter v-if="!topic && user" :key="'center-' + user.userId" :admin="user.role === 'ADMIN'" @mine="search = ''; category = ''; switchFeed('mine')" />
    <SavedComments v-if="!topic && user" :key="'saved-' + user.userId" />
    <RouterLink v-if="topic && focus" class="back" :to="location(topic)">查看全部评论</RouterLink>
    <p v-if="draftWarning" role="alert">{{ draftWarning }}</p>
    <p v-if="error" role="alert">{{ error }} <button :disabled="sending" @click="load">重新加载</button></p>
    <p v-if="loading" role="status">正在加载讨论…</p>
    <fieldset :disabled="sending || loading">
      <template v-if="!topic">
        <form v-if="composing" class="card compose" @submit.prevent="submit('post')">
          <div class="row"><h2>发起讨论</h2><small>草稿暂存于当前标签页</small>
            <select v-model="draft.category" aria-label="帖子分类"><option v-for="c in categories" :key="c">{{ c }}</option></select>
          </div>
          <input v-model="draft.title" required maxlength="100" placeholder="用一句话概括你的问题或经验" aria-label="帖子标题">
          <textarea v-model="draft.body" required maxlength="4000" rows="6" placeholder="补充背景、具体问题或你的做法…" aria-label="帖子正文"></textarea>
          <small>以 {{ user?.username }} 发布，所有登录用户可见。请勿填写联系方式、证件号码等隐私信息。</small>
          <div class="row"><small>{{ draft.body.length }} / 4000</small><button class="primary" :disabled="!draft.title.trim() || !draft.body.trim()">发布帖子</button></div>
        </form>
        <div class="row tools">
          <nav aria-label="讨论分类">
            <button v-for="c in ['', ...categories]" :key="c" :aria-pressed="category === c" @click="filter(c)">{{ c || '全部' }}</button>
          </nav>
          <form class="search" @submit.prevent="filter(category)">
            <input v-model="search" type="search" maxlength="80" placeholder="搜索标题或正文" aria-label="搜索帖子">
            <button>搜索</button>
          </form>
        </div>
        <div class="row feed">
          <nav aria-label="帖子列表">
            <button v-for="(label, key) in feeds" :key="key" :aria-pressed="feed === key" @click="switchFeed(key)">{{ label }}</button>
          </nav>
          <button class="refresh" aria-label="刷新列表" title="刷新列表" @click="load">↻</button>
        </div>
        <small v-if="feed === 'hot'">按评论数 × 2 加点赞数排序，同分时新帖优先。</small>
        <div v-if="posts.length" class="card">
          <RouterLink v-for="post in posts.slice(0, 10)" :key="post.id" class="entry" :to="location(post.id)">
            <span class="tag">{{ post.category }}</span>
            <h2>{{ post.title }}</h2>
            <p class="excerpt">{{ post.body }}</p>
            <div class="row"><small>{{ post.author }} · {{ date(post.createdAt) }}</small><strong>{{ post.saved ? '已收藏　' : '' }}{{ post.likes }} 赞　{{ post.count }} 条评论</strong></div>
          </RouterLink>
        </div>
        <div v-else-if="!loading && !error" class="card empty">
          <h2>{{ query || category || listPage ? '没有找到相关讨论' : feed === 'saved' ? '还没有收藏，打开感兴趣的帖子即可收藏' : feed === 'mine' ? '还没有发布过帖子' : feed === 'unanswered' ? '暂时没有待回复的帖子' : '还没有帖子，来聊聊你的求职经历吧' }}</h2>
          <button v-if="query || category || listPage || feed !== 'latest'" @click="search = ''; feed = 'latest'; filter('')">查看全部</button>
          <button v-else @click="composing = true">发起第一条讨论</button>
        </div>
      </template>
      <template v-else-if="thread">
        <article class="card">
          <span class="tag">{{ thread.post.category }}</span>
          <h1>{{ thread.post.title }}</h1>
          <div class="row"><small>{{ thread.post.author }} · {{ date(thread.post.createdAt) }}</small>
            <button v-if="!thread.post.canDelete" @click="report()">举报帖子</button>
            <button v-if="thread.post.canDelete" class="danger" @click="submit('delete')">删除帖子</button>
          </div>
          <p class="body">{{ thread.post.body }}</p>
          <div class="row actions">
            <div>
              <button :aria-pressed="thread.post.liked" @click="react(thread.post, 'like')">{{ thread.post.liked ? '已点赞' : '点赞' }} · {{ thread.post.likes }}</button>
              <button :aria-pressed="thread.post.saved" @click="react(thread.post, 'save')">{{ thread.post.saved ? '★ 已收藏' : '☆ 收藏' }}</button>
            </div>
            <button @click="copyLink">{{ copied ? '链接已复制' : '复制链接' }}</button>
          </div>
        </article>
        <section class="card">
          <div class="row"><h2>{{ focus ? '回复详情' : '评论 · ' + thread.post.count }}</h2><button @click="load">刷新</button></div>
          <form class="compose" @submit.prevent="submit('comment')">
            <div v-if="replying" class="row"><small>回复 {{ replying.author }} · {{ replying.body.slice(0, 40) }}</small>
              <button type="button" @click="replying = undefined">取消回复</button>
            </div>
            <textarea ref="editor" v-model="message" rows="3" maxlength="1000" required aria-label="评论内容" placeholder="写下你的建议或追问，草稿暂存于当前标签页…"></textarea>
            <div class="row"><small>{{ user?.username }} · 登录用户可见 · {{ message.length }}/1000</small>
              <button class="primary" :disabled="!message.trim()">{{ replying ? '发布回复' : focus ? '评论原帖' : '发表评论' }}</button>
            </div>
          </form>
          <p v-if="!thread.post.count" class="empty">暂无评论，分享一下你的想法吧。</p>
          <small v-if="!focus && thread.post.count">按最近互动排序 · 每组预览最新两条回复</small>
          <section v-for="group in thread.groups" :key="group.root.id" class="discussion">
            <article v-for="item in [group.root, ...group.replies]" :key="item.id"
              :class="{ nested: item.id !== group.root.id, selected: item.id === focus }">
              <div class="byline">
                <span class="avatar" aria-hidden="true">{{ Array.from(item.author)[0] }}</span>
                <strong>{{ item.author }}</strong>
                <small v-if="item.isReply">回复 {{ item.replyAuthor || '已删除的评论' }}</small>
                <small class="stamp">{{ date(item.createdAt) }}</small>
              </div>
              <p class="body">{{ item.body }}</p>
              <div class="tools-row">
                <button :aria-pressed="item.liked" @click="react(item, 'like')">{{ item.liked ? '已赞' : '点赞' }} · {{ item.likes }}</button>
                <button :aria-pressed="item.saved" @click="react(item, 'save')">{{ item.saved ? '★ 已收藏' : '☆ 收藏' }}</button>
                <button @click="reply(item)">回复</button>
                <button v-if="!item.canDelete" @click="report(item.id)">举报</button>
                <button v-if="item.canDelete" class="danger" @click="submit('delete', item.id)">删除</button>
              </div>
            </article>
            <RouterLink v-if="!focus && group.total > 2" class="more"
              :to="{path:'/community',query:{...route.query,focus:group.root.id}}">查看全部 {{ group.total }} 条回复 →</RouterLink>
            <RouterLink v-if="focus" class="more" :to="location(topic)">收起回复 · 返回全部评论</RouterLink>
          </section>
        </section>
      </template>
      <div v-if="topic ? thread && (commentPage || thread.hasMore) : listPage || posts.length > 10" class="row pager">
        <button :disabled="!(topic ? commentPage : listPage)" @click="turn(-1)">上一页</button>
        第 {{ (topic ? commentPage : listPage) + 1 }} 页
        <button :disabled="topic ? !thread?.hasMore : posts.length <= 10" @click="turn(1)">下一页</button>
      </div>
    </fieldset>
  </section>
</template>

<style scoped>
.forum { max-width: 960px; margin: auto; padding: 28px 24px 64px; color: #193553; overflow-wrap: anywhere; }
fieldset { min-width: 0; padding: 0; margin: 0; border: none; }
.row, nav, .search { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.row { justify-content: space-between; }
.banner {
  padding: 28px 32px; margin-bottom: 24px; border-radius: 24px;
  background: radial-gradient(circle at 84% 140%, #d7ebff 0 20%, transparent 20.3%),
    radial-gradient(circle at 90% 130%, #eaf6ff 0 32%, transparent 32.3%), linear-gradient(110deg, #fff, #d7e6ff);
  border: 1px solid white; box-shadow: 0 8px 28px #2949790c;
}
.feed, .actions { border-top: 1px solid #d9e5f1; padding-top: 12px; margin-top: 14px; }
.feed .refresh { font-size: 21px; padding: 4px 8px; line-height: 1.3; }
.feed button[aria-pressed=true] { background: transparent; box-shadow: inset 0 -2px #245bc9; border-radius: 0; }
.actions button { border: 1px solid #d9e5f1; margin-right: 4px; }
.tools { padding: 8px; border-radius: 16px; background: #ffffffba; }
.search input { max-width: 200px; }
@media (max-width: 600px) { .banner { padding: 18px; } .search input { max-width: none; } }
h1, h2, p { margin: 0; }
h1 { font-size: clamp(24px, 4vw, 32px); margin: 8px 0; }
h2 { font-size: 18px; margin: 8px 0; }
p, small { color: #536c83; line-height: 1.7; }
a { text-decoration: none; color: #2459ae; }
.card { background: #fff; border: 1px solid #d9e5f1; border-radius: 18px; box-shadow: 0 6px 22px #2949790a; margin: 16px 0; }
article.card, section.card, form.card, .entry { padding: 22px 26px; }
.entry { display: block; color: inherit; border-radius: 18px; }
.entry:hover { background: #f5f9ff; }
.entry + .entry, .comment { border-top: 1px solid #e6edf6; border-top-left-radius: 0; border-top-right-radius: 0; }
.entry strong, .tag { font-size: 13px; color: #2459ae; }
.tag, button[aria-pressed=true] { background: #e4efff; border-radius: 10px; font-weight: 600; }
.tag { display: inline-block; padding: 4px 10px; }
.excerpt { white-space: nowrap; overflow: hidden; text-overflow: ellipsis; margin-bottom: 14px; }
.compose { display: grid; gap: 12px; margin: 12px 0 24px; }
.comment { padding: 20px 0 10px; }
.body { white-space: pre-wrap; margin: 14px 0; color: #243d56; }
button, input, textarea, select { font: inherit; font-size: 14px; border-radius: 10px; padding: 10px 12px; }
input, textarea, select { border: 1px solid #c7d7e7; background: white; color: inherit; min-width: 0; box-sizing: border-box; }
textarea { resize: vertical; width: 100%; line-height: 1.6; }
button { cursor: pointer; color: #2459ae; border: none; background: transparent; }
button:hover { background: #deebff; }
button:disabled { opacity: .5; cursor: default; }
.primary { background: #245bc9; color: white; padding-inline: 20px; }
.primary:hover { background: #17459f; }
.danger, [role=alert] { color: #ae3434; }
.empty { text-align: center; padding: 44px 16px; }
@media (max-width: 600px) {
  .forum { padding: 16px 12px 40px; }
  article.card, section.card, form.card, .entry { padding: 16px; }
  nav { gap: 0; }
  .feed { flex-wrap: nowrap; gap: 2px; }
  .feed nav { flex: 1; justify-content: space-between; }
  .feed nav button { padding-inline: 3px; }
  nav button { padding: 9px 6px; font-size: 13px; }
  .search { width: 100%; }
  .search input { flex: 1; }
}
.discussion { scroll-margin-top: 145px; margin-top: 16px; padding: 18px 0 4px; border-top: 1px solid #dce6f0; }
.byline, .tools-row { display:flex; align-items:center; flex-wrap:wrap; gap: 6px; }
.avatar { width:30px; height:30px; border-radius:50%; background:#deebff; display:grid; place-items:center; color:#2852ab; font-weight:600; }
.stamp, .tools-row .danger { margin-left:auto; }
.discussion .body { margin:8px 0 8px 36px; }
.tools-row { margin-left:26px; }
.tools-row button { padding:7px 9px; font-size:13px; }
.nested { background:#f5f8fc; margin:10px 0 0 36px; border-radius:12px; padding:12px; }
.selected { box-shadow:inset 3px 0 #5082db; padding-left:12px; }
.more, .back { display:inline-block; margin:12px 0 0 36px; font-size:14px; }
@media(max-width:600px) {
  .nested { margin-left:10px; padding:10px; }
  .discussion .body, .tools-row { margin-left:0; }
  .tools-row { gap:0; }
  .tools-row button { padding:9px 6px; }
  .stamp { font-size:11px; }
}
</style>
