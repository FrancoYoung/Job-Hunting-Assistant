<script setup lang="ts">
import CommunityCenter from '../components/CommunityCenter.vue'
import SavedComments from '../components/SavedComments.vue'
import ForumInbox from '../components/ForumInbox.vue'
import ForumAvatar from '../components/ForumAvatar.vue'
import ForumIcon from '../components/ForumIcon.vue'
import ForumPostCard from '../components/ForumPostCard.vue'
import ForumCommentEditor from '../components/ForumCommentEditor.vue'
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
const feeds = { latest: '最新', hot: '热门', unanswered: '等你来答' } as const
const categoryIcons = { '简历交流': 'resume', '面试经验': 'interview', '实习校招': 'work', '求职问答': 'question' } as const
const boards = [{ id: '', label: '全部讨论', icon: 'all' as const },
  ...categories.map(id => ({ id, label: id, icon: categoryIcons[id] }))]
const personal = computed(() => [
  { id: 'inbox', label: '互动消息', icon: 'bell' },
  { id: 'mine', label: '我的帖子', icon: 'posts' },
  { id: 'saved', label: '我的收藏', icon: 'bookmark' },
  { id: 'profile', label: '个人主页', icon: 'person' },
  ...(user.value?.role === 'ADMIN' ? [{ id: 'review', label: '举报审核', icon: 'shield' }] as const : []),
] as const)
const panel = ref<'inbox' | 'profile' | 'review' | 'comments'>()
const unread = ref(0)
const feed = ref<Feed>('latest')
const isPublicFeed = computed(() => !panel.value && feed.value !== 'saved' && feed.value !== 'mine')
const activeNav = computed(() => panel.value === 'comments' ? 'saved' : panel.value || (isPublicFeed.value ? category.value : feed.value))
const personalLabel = computed(() => personal.value.find(item => item.id === activeNav.value)?.label)
const copied = ref(false)
const listPage = ref(0)
const commentPage = ref(0)
const composing = ref(false)
const titleInput = ref<HTMLInputElement>()
const pageTop = ref<HTMLElement>()
const blank = () => ({ category: category.value || '求职问答', title: '', body: '' })
const draft = ref(blank())
const message = ref('')
const replying = ref<Pick<ForumComment, 'id' | 'author' | 'body'>>()
const inlineReply = computed(() => replying.value && thread.value?.groups.some(group =>
  group.root.id === replying.value?.id || group.replies.some(item => item.id === replying.value?.id)))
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
const emptyTitle = computed(() => {
  if (query.value || category.value) return '没有找到相关讨论'
  if (feed.value === 'saved') return '还没有收藏帖子'
  if (feed.value === 'mine') return '你还没有发布过帖子'
  if (feed.value === 'unanswered') return '暂时没有待回复的帖子'
  return '来发起第一条讨论吧'
})
const loading = ref(false)
const sending = ref(false)
const error = ref('')
const date = (time: number) => new Date(time).toLocaleString('zh-CN', { dateStyle: 'medium', timeStyle: 'short' })
const location = (post?: string) => ({ path: '/community', query: { category: category.value || undefined, post } })
let generation = 0

async function load() {
  const token = ++generation
  if (!topic.value && panel.value) {
    loading.value = false
    error.value = ''
    return
  }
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
          if (token === generation) {
            const target = document.querySelector('.forum .discussion .selected') ?? document.querySelector('.forum .discussion')
            target?.scrollIntoView({ block: 'start' })
          }
        }
      }
    } else {
      let result = await forum.list(category.value, query.value, listPage.value, feed.value)
      if (token === generation && !result.length && listPage.value > 0) {
        listPage.value--
        result = await forum.list(category.value, query.value, listPage.value, feed.value)
      }
      if (token === generation) posts.value = result
    }
  } catch (cause) {
    if (token === generation) {
      if (!topic.value) posts.value = []
      error.value = cause instanceof Error ? cause.message : '加载失败，请重试。'
    }
  } finally {
    if (token === generation) loading.value = false
  }
}
watch(epoch, () => {
  panel.value = undefined
  feed.value = 'latest'
  query.value = search.value = ''
  listPage.value = unread.value = 0
  draftWarning.value = ''
  restoring = true
  draft.value = blank()
  restoring = false
  composing.value = false
  posts.value = []
  sending.value = false
})
watch([topic, focus, epoch], () => {
  pageTop.value?.scrollIntoView?.({ block: 'start' })
  copied.value = false
  thread.value = undefined
  restoring = true
  message.value = ''
  replying.value = undefined
  const saved = readDraft(topic.value)
  if (typeof saved?.body === 'string') {
    if (!topic.value && !panel.value && typeof saved.title === 'string' && categories.includes(saved.category)) {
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
  panel.value = undefined
  feed.value = value
  filter(category.value)
}
function navigate(value: string) {
  if (!isPublicFeed.value || !boards.some(board => board.id === value)) search.value = query.value = ''
  composing.value = false
  panel.value = undefined
  category.value = ''
  if (value === 'mine' || value === 'saved') {
    feed.value = value
  } else if (value === 'inbox' || value === 'profile' || value === 'comments' || (value === 'review' && user.value?.role === 'ADMIN')) {
    panel.value = value
  } else {
    if (feed.value === 'mine' || feed.value === 'saved') feed.value = 'latest'
    category.value = categories.find(c => c === value) ?? ''
  }
  pageTop.value?.scrollIntoView?.({ block: 'start' })
  filter(category.value)
}
function runSearch() {
  if (panel.value) {
    panel.value = undefined
    feed.value = 'latest'
  }
  filter(category.value)
}
async function toggleEditor() {
  composing.value = !composing.value
  if (composing.value) {
    await nextTick()
    titleInput.value?.focus()
  }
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
    } else {
      post.saved = enabled
      if (!topic.value && feed.value === 'saved' && !enabled) await load()
    }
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
  query.value = search.value.trim()
  listPage.value = 0
  if (topic.value) {
    void router.push(location())
    return
  }
  posts.value = []
  if (route.query.category !== (value || undefined)) void router.replace(location())
  void load()
}
function turn(delta: number) {
  const page = topic.value ? commentPage : listPage
  page.value += delta
  if (!topic.value) {
    posts.value = []
    pageTop.value?.scrollIntoView?.({ block: 'start' })
  }
  void load()
}
async function reply(item: ForumComment) {
  replying.value = item
  await nextTick()
  pageTop.value?.querySelector<HTMLTextAreaElement>('.comment-editor textarea')?.focus()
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
  <section ref="pageTop" class="forum" aria-label="求职社区">
    <div class="forum-frame">
      <header class="forum-header">
        <h1>求职社区</h1>
        <template v-if="!topic">
          <form class="search" role="search" @submit.prevent="runSearch">
            <button type="submit" aria-label="搜索帖子" :disabled="sending"><ForumIcon name="search" /></button>
            <input v-model="search" type="search" maxlength="80" placeholder="搜索讨论" aria-label="搜索标题或正文"
              @search="!search && query && runSearch()">
          </form>
          <button type="button" class="primary" :aria-expanded="composing" :disabled="sending" @click="toggleEditor">
            <ForumIcon :name="composing ? 'close' : 'plus'" />{{ composing ? '收起编辑' : '发起讨论' }}
          </button>
        </template>
        <RouterLink v-else class="back" :to="location()"><ForumIcon name="back" />返回{{ personalLabel || '讨论列表' }}</RouterLink>
      </header>

      <div class="forum-layout">
        <aside class="sidebar">
          <nav aria-label="讨论板块">
            <h2>讨论板块</h2>
            <button v-for="item in boards" :key="item.id" type="button" :aria-pressed="activeNav === item.id"
              :disabled="sending" @click="navigate(item.id)">
              <ForumIcon :name="item.icon" />{{ item.label }}
            </button>
          </nav>
          <nav aria-label="我的社区">
            <h2>我的社区</h2>
            <button v-for="item in personal" :key="item.id" type="button" :aria-pressed="activeNav === item.id"
              :disabled="sending" @click="navigate(item.id)">
              <ForumIcon :name="item.icon" />{{ item.label }}
              <span v-if="item.id === 'inbox' && unread" class="unread">{{ unread }}</span>
            </button>
          </nav>
        </aside>

        <div class="stream">
          <div v-if="!topic" class="mobile-nav">
            <label>
              <ForumIcon name="all" />
              <select aria-label="讨论板块" :disabled="sending" :value="personalLabel ? 'personal' : category"
                @change="navigate(($event.target as HTMLSelectElement).value)">
                <option v-if="personalLabel" disabled value="personal">讨论板块</option>
                <option v-for="item in boards" :key="item.id" :value="item.id">{{ item.label }}</option>
              </select>
            </label>
            <label>
              <ForumIcon name="person" />
              <select aria-label="我的社区" :disabled="sending" :value="personalLabel ? activeNav : ''"
                @change="navigate(($event.target as HTMLSelectElement).value)">
                <option disabled value="">我的社区</option>
                <option v-for="item in personal" :key="item.id" :value="item.id">{{ item.label }}</option>
              </select>
              <span v-if="unread" class="unread">{{ unread }}</span>
            </label>
          </div>

          <p v-if="draftWarning" role="alert">{{ draftWarning }}</p>
          <p v-if="error" role="alert">{{ error }} <button :disabled="sending" @click="load">重新加载</button></p>
          <form v-if="composing && !topic" class="surface compose" @submit.prevent="submit('post')">
            <div class="row">
              <h2>发起讨论</h2>
              <select v-model="draft.category" aria-label="帖子分类" :disabled="sending">
                <option v-for="c in categories" :key="c">{{ c }}</option>
              </select>
            </div>
            <input ref="titleInput" v-model="draft.title" required maxlength="100" :disabled="sending"
              placeholder="用一句话概括你的问题或经验" aria-label="帖子标题">
            <textarea v-model="draft.body" required maxlength="4000" rows="6" :disabled="sending"
              placeholder="补充背景、具体问题或你的做法…" aria-label="帖子正文" />
            <small>以 {{ user?.username }} 发布，所有登录用户可见。请勿填写联系方式、证件号码等隐私信息。</small>
            <div class="row">
              <small>草稿暂存于当前标签页 · {{ draft.body.length }} / 4000</small>
              <button class="primary" :disabled="loading || sending || !draft.title.trim() || !draft.body.trim()">发布帖子</button>
            </div>
          </form>

          <div v-if="!topic" class="stream-top row">
            <nav v-if="isPublicFeed" class="tabs" aria-label="帖子列表">
              <button v-for="(label, key) in feeds" :key="key" :aria-pressed="feed === key" :disabled="sending"
                @click="switchFeed(key)">{{ label }}</button>
            </nav>
            <template v-else>
              <h2>{{ personalLabel }}</h2>
              <nav v-if="activeNav === 'saved'" class="tabs saved-tabs" aria-label="收藏类型">
                <button :aria-pressed="!panel" :disabled="sending" @click="navigate('saved')">帖子</button>
                <button :aria-pressed="panel === 'comments'" :disabled="sending" @click="navigate('comments')">评论</button>
              </nav>
            </template>
            <button v-if="!panel" class="refresh" aria-label="刷新列表" title="刷新列表" :disabled="sending || loading" @click="load">
              <ForumIcon name="refresh" />
            </button>
          </div>
          <section v-if="user && !topic" v-show="panel" class="surface personal-panel">
            <ForumInbox v-show="panel === 'inbox'" :key="user.userId" :owner="user.userId" @unread="unread = $event" />
            <CommunityCenter v-if="panel === 'profile' || (panel === 'review' && user.role === 'ADMIN')"
              :key="user.userId + ':' + panel" :admin="user.role === 'ADMIN'" :review="panel === 'review'" @mine="navigate('mine')" />
            <SavedComments v-if="panel === 'comments'" :key="'saved-' + user.userId" />
          </section>

          <fieldset v-if="topic || !panel" :disabled="sending || loading" :aria-busy="loading">
            <template v-if="!topic">
              <div v-if="query" class="search-filter row">
                <span>搜索「{{ query }}」</span>
                <button @click="search = ''; runSearch()"><ForumIcon name="close" />清除搜索</button>
              </div>
              <p v-if="loading" role="status">正在加载讨论…</p>
              <div v-if="posts.length" class="cards">
                <ForumPostCard v-for="post in posts.slice(0, 10)" :key="post.id" :post="post" :to="location(post.id)" @react="react" />
              </div>
              <div v-else-if="!loading && !error" class="surface empty">
                <div class="empty-icon"><ForumIcon :name="query ? 'search' : feed === 'saved' ? 'bookmark' : 'interview'" /></div>
                <h2>{{ emptyTitle }}</h2>
                <p v-if="!query && !category && feed === 'latest'">聊聊一次面试、一段实习，或是你正在纠结的求职选择。</p>
                <button v-if="query || category || feed === 'saved' || feed === 'unanswered'" @click="search = ''; feed = 'latest'; navigate('')">查看全部讨论</button>
                <button v-else-if="!composing" class="primary" @click="toggleEditor"><ForumIcon name="plus" />发起讨论</button>
              </div>
            </template>

            <template v-else-if="thread">
              <RouterLink v-if="focus" class="back" :to="location(topic)"><ForumIcon name="back" />查看全部评论</RouterLink>
              <ForumPostCard :post="thread.post" @react="react">
                <button class="text-button" @click="copyLink"><ForumIcon name="link" />{{ copied ? '已复制' : '复制链接' }}</button>
                <button v-if="thread.post.canDelete" class="text-button danger" @click="submit('delete')">删除帖子</button>
                <button v-else class="text-button" @click="report()">举报帖子</button>
              </ForumPostCard>
              <section class="surface comments">
                <div class="row">
                  <h2>{{ focus ? '回复详情' : '评论 · ' + thread.post.count }}</h2>
                  <button class="refresh" aria-label="刷新评论" @click="load"><ForumIcon name="refresh" /></button>
                </div>
                <ForumCommentEditor v-if="!inlineReply" v-model="message" :reply="replying" :focused="!!focus"
                  @cancel="replying = undefined" @submit="submit('comment')" />
                <p v-if="!thread.post.count" class="quiet">暂无评论，分享一下你的想法吧。</p>
                <small v-else-if="!focus">按最近互动排序 · 每组预览最新两条回复</small>
                <section v-for="group in thread.groups" :key="group.root.id" class="discussion">
                  <article v-for="item in [group.root, ...group.replies]" :key="item.id"
                    :class="{ nested: item.id !== group.root.id, selected: item.id === focus }">
                    <div class="byline">
                      <ForumAvatar :author="item.author" />
                      <strong>{{ item.author }}</strong>
                      <small v-if="item.isReply">回复 {{ item.replyAuthor || '已删除的评论' }}</small>
                      <small class="stamp">{{ date(item.createdAt) }}</small>
                    </div>
                    <p class="body">{{ item.body }}</p>
                    <div class="tools-row">
                      <button :aria-pressed="item.liked" @click="react(item, 'like')"><ForumIcon name="like" :filled="item.liked" />{{ item.likes || '点赞' }}</button>
                      <button @click="reply(item)"><ForumIcon name="reply" />回复</button>
                      <button :aria-pressed="item.saved" @click="react(item, 'save')"><ForumIcon name="bookmark" :filled="item.saved" />{{ item.saved ? '已收藏' : '收藏' }}</button>
                      <button v-if="item.canDelete" class="danger" @click="submit('delete', item.id)">删除</button>
                      <button v-else @click="report(item.id)">举报</button>
                    </div>
                    <ForumCommentEditor v-if="replying?.id === item.id" v-model="message" :reply="replying" :focused="!!focus"
                      @cancel="replying = undefined" @submit="submit('comment')" />
                  </article>
                  <RouterLink v-if="!focus && group.total > 2" class="more"
                    :to="{ path: '/community', query: { ...route.query, focus: group.root.id } }">查看全部 {{ group.total }} 条回复 →</RouterLink>
                  <RouterLink v-if="focus" class="more" :to="location(topic)">收起回复 · 返回全部评论</RouterLink>
                </section>
              </section>
            </template>
            <p v-else-if="loading" role="status">正在加载讨论…</p>
            <div v-if="topic ? thread && (commentPage || thread.hasMore) : listPage || posts.length > 10" class="pager">
              <button :disabled="!(topic ? commentPage : listPage)" @click="turn(-1)">上一页</button>
              <span>第 {{ (topic ? commentPage : listPage) + 1 }} 页</span>
              <button :disabled="topic ? !thread?.hasMore : posts.length <= 10" @click="turn(1)">下一页</button>
            </div>
          </fieldset>
        </div>
      </div>
    </div>
  </section>
</template>

<style scoped src="./forum.css"></style>
