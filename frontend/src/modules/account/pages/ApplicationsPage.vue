<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { getTargetDetails } from '@/modules/jobs'
import { getResume } from '@/modules/resume'
import { ApiError } from '@/shared/api/http'
import { useAccountSession } from '../session'
import { useJobJourney } from '../journey'
import { applicationApi, appointmentOrder, appointmentTitle, exportedResumeNote, hasAppointment, localDay, matchesApplication, stageLabels, stages, type Application, type ApplicationInitial, type Stage } from '../applications'
import ApplicationCalendar from '../components/ApplicationCalendar.vue'
import ApplicationEditor from '../components/ApplicationEditor.vue'

type Editor = { item?: Application; initial?: ApplicationInitial; day?: string }
const account = useAccountSession()
const journey = useJobJourney()
const route = useRoute()
const router = useRouter()
const records = ref<Application[]>([])
const editor = ref<Editor>()
const keyword = ref('')
const filter = ref<Stage | 'ALL'>('ALL')
const loading = ref(false)
const importing = ref(false)
const loadError = ref('')
const targetError = ref('')
const feedback = ref('')
const now = ref(new Date())
let listRun = 0
let importRun = 0
let minuteTimer: ReturnType<typeof setInterval>

const matches = computed(() => records.value.filter(row => matchesApplication(row, keyword.value)))
const options = computed(() => [
  { value: 'ALL' as const, label: '全部', count: matches.value.length },
  ...stages.map(stage => ({ value: stage, label: stageLabels[stage], count: matches.value.filter(row => row.stage === stage).length })),
])
const visible = computed(() => matches.value
  .filter(row => filter.value === 'ALL' || row.stage === filter.value)
  .sort(appointmentOrder))
const todayCount = computed(() => records.value.filter(row => hasAppointment(row) && localDay(new Date(row.nextAt)) === localDay(now.value)).length)
const overdue = computed(() => records.value.filter(row => hasAppointment(row) && Date.parse(row.nextAt) < now.value.getTime()).length)

function resetFilters() {
  keyword.value = ''
  filter.value = 'ALL'
}

async function load() {
  const current = ++listRun
  loading.value = true
  loadError.value = ''
  try {
    const rows = await applicationApi.list()
    if (current === listRun) records.value = rows
  } catch (cause) {
    if (current !== listRun) return
    loadError.value = cause instanceof ApiError && cause.status === 501
      ? '投递记录服务尚未开启，请稍后再试。' : '投递记录读取失败，请重试。'
  } finally {
    if (current === listRun) loading.value = false
  }
}

async function fromTarget(id: unknown) {
  const current = ++importRun
  targetError.value = ''
  importing.value = false
  if (id == null || !account.isAuthenticated.value) return
  if (typeof id !== 'string' || !/^[\w-]{1,128}$/.test(id)) {
    targetError.value = '岗位链接无效，请从求职向导重新选择。'
    return
  }
  importing.value = true
  try {
    const result = await getTargetDetails(id)
    if (current !== importRun || editor.value) return
    if (result.target.targetId !== id) throw new Error('岗位信息不匹配')
    const initial: ApplicationInitial = { company: result.company || '', position: result.target.title }
    if (route.query.fromExport === '1') {
      const receipt = journey.state.value.exported
      if (receipt?.targetId === id && journey.state.value.active) {
        try {
          const resume = await getResume(receipt.resumeId)
          if (current !== importRun || editor.value) return
          initial.resumeNote = exportedResumeNote(resume, journey.state.value.exported, id)
        } catch {
          if (current !== importRun || editor.value) return
          initial.resumeNotice = '暂时无法核对简历版本，仍可记录投递计划。'
        }
      }
      if (!initial.resumeNote && !initial.resumeNotice) initial.resumeNotice = '导出记录已变化，请重新核对简历版本。'
    }
    openEditor({ initial })
    await router.replace({ name: 'ApplicationsPage' })
  } catch {
    if (current === importRun) targetError.value = '暂时无法带入岗位，可重试或手动添加。'
  } finally {
    if (current === importRun) importing.value = false
  }
}

watch([account.epoch, () => account.user.value?.userId], () => {
  listRun++
  importRun++
  editor.value = undefined
  records.value = []
  resetFilters()
  feedback.value = ''
  if (account.isAuthenticated.value) void load()
}, { immediate: true, flush: 'sync' })
watch([() => route.query.targetId, () => route.query.fromExport, account.epoch], ([id]) => { void fromTarget(id) }, { immediate: true })
onMounted(() => { minuteTimer = setInterval(() => { now.value = new Date() }, 60_000) })
onBeforeUnmount(() => {
  clearInterval(minuteTimer)
  listRun++
  importRun++
})

function openEditor(value: Editor) {
  feedback.value = ''
  if (targetError.value) {
    targetError.value = ''
    void router.replace({ name: 'ApplicationsPage' })
  }
  editor.value = value
}

function saved(item: Application) {
  const creating = !editor.value?.item
  editor.value = undefined
  listRun++
  loading.value = false
  records.value = [item, ...records.value.filter(row => row.id !== item.id)]
  if (creating || !visible.value.some(row => row.id === item.id)) resetFilters()
  feedback.value = creating ? '已添加投递记录' : '修改已保存'
  if (creating || loadError.value) void load()
}

function removed(id: string) {
  editor.value = undefined
  listRun++
  loading.value = false
  records.value = records.value.filter(row => row.id !== id)
  feedback.value = '投递记录已删除'
}
function timeLabel(value: string) {
  const time = new Date(value)
  const date = localDay(time) === localDay(now.value) ? '今天' : time.toLocaleDateString('zh-CN', {
    year: time.getFullYear() !== now.value.getFullYear() ? 'numeric' : undefined, month: 'short', day: 'numeric',
  })
  return date + ' ' + time.toLocaleTimeString('zh-CN', { hour: '2-digit', minute: '2-digit', hour12: false })
}
</script>

<template>
  <section class="tracker" aria-labelledby="tracker-title">
    <header class="headline">
      <div>
        <h1 id="tracker-title">投递追踪<span aria-hidden="true">。</span></h1>
        <p v-if="records.length">共 {{ records.length }} 个岗位 · 今天 {{ todayCount }} 项安排<span v-if="overdue" class="overdue"> · {{ overdue }} 项时间已过</span></p>
        <p v-else>记录投递进展，把截止日期和面试安排放进日历。</p>
      </div>
      <button class="add" :disabled="importing" @click="openEditor({})">＋ 新增记录</button>
    </header>
    <p v-if="importing" role="status">正在带入岗位信息…</p>
    <p v-if="targetError" class="warning" role="alert">{{ targetError }} <button @click="fromTarget(route.query.targetId)">重新读取岗位</button></p>
    <div class="workspace">
      <section class="board" aria-label="我的投递记录">
        <div class="toolbar">
          <h2>投递记录</h2>
          <label class="search"><input v-model="keyword" type="search" placeholder="搜索公司、岗位或备注" aria-label="搜索投递记录" /></label>
          <button type="button" class="refresh" :disabled="loading" @click="load">刷新</button>
        </div>
        <div class="stages" role="group" aria-label="按投递阶段筛选">
          <button v-for="option in options" :key="option.value" :aria-pressed="option.value === filter" @click="filter = option.value">
            {{ option.label }} <span>{{ option.count }}</span>
          </button>
        </div>
        <p v-if="feedback" class="feedback" role="status">{{ feedback }}</p>
        <p v-if="loadError" class="warning" role="alert">{{ loadError }} <button @click="load">重新读取</button></p>
        <p v-if="loading" class="read-state" role="status">正在读取投递记录…</p>
        <ul v-if="visible.length" class="positions">
          <li v-for="entry in visible" :key="entry.id">
            <button class="entry" :data-stage="entry.stage" @click="openEditor({ item: entry })">
              <span class="monogram" aria-hidden="true">{{ Array.from(entry.company)[0] }}</span>
              <span class="description"><strong>{{ entry.position }}</strong><span>{{ entry.company }}</span>
                <small v-if="entry.note">{{ entry.note }}</small>
              </span>
              <span class="tag">{{ stageLabels[entry.stage] }}</span>
              <span v-if="hasAppointment(entry)" class="deadline" :class="{ overdue: Date.parse(entry.nextAt) < now.getTime() }">
                <span>{{ appointmentTitle(entry.stage) }}{{ Date.parse(entry.nextAt) < now.getTime() ? ' · 已过' : '' }}</span>
                <time :datetime="entry.nextAt">{{ timeLabel(entry.nextAt) }}</time>
              </span>
              <span v-else class="deadline">{{ entry.stage === 'CLOSED' ? '已归档' : '添加日程' }}</span>
              <span class="edit">编辑</span>
            </button>
          </li>
        </ul>
        <div v-else-if="!loading && !loadError && records.length" class="empty">
          <h3>没有找到符合条件的记录</h3>
          <button class="text-action" @click="resetFilters">清除筛选</button>
        </div>
        <div v-else-if="!loading && !loadError" class="empty">
          <div class="paper" aria-hidden="true"><span></span><span></span><span></span></div>
          <h3>准备投哪家公司？</h3>
          <p>从一个感兴趣的岗位开始，记录下一步安排。</p>
          <RouterLink to="/journey">从求职向导选择岗位 →</RouterLink>
        </div>
      </section>
      <ApplicationCalendar v-if="records.length || (!loading && !loadError)" :entries="records" :now="now" @edit="openEditor({ item: $event })" @add="openEditor({ day: $event })" />
    </div>
    <ApplicationEditor v-if="editor" :item="editor.item" :initial="editor.initial" :day="editor.day" :records="records"
      @close="editor = undefined" @saved="saved" @removed="removed" @refresh="load" />
  </section>
</template>

<style scoped src="./applications.css"></style>
