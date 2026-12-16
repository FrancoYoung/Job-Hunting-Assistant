<script setup lang="ts">
import { computed, ref } from 'vue'
import { appointmentOrder, appointmentTitle, downloadCalendar, hasAppointment, localDay, monthGrid, type Application } from '../applications'

const props = defineProps<{ entries: Application[]; now: Date }>()
const emit = defineEmits<{ edit: [item: Application]; add: [day: string] }>()
const month = ref(new Date(props.now.getFullYear(), props.now.getMonth(), 1))
const selected = ref('')
const dates = computed(() => monthGrid(month.value))
const timed = computed(() => props.entries.filter(hasAppointment).sort(appointmentOrder))
const upcoming = computed(() => timed.value.filter(item => Date.parse(item.nextAt) >= props.now.getTime()))
const dayLabel = (date: Date) => date.toLocaleDateString('zh-CN', { month: 'long', day: 'numeric' })
const byDay = computed(() => {
  const days = new Map<string, typeof timed.value>()
  for (const item of timed.value) {
    const key = localDay(new Date(item.nextAt))
    if (!days.has(key)) days.set(key, [])
    days.get(key)!.push(item)
  }
  return days
})
const visible = computed(() => selected.value ? byDay.value.get(selected.value) ?? [] : upcoming.value.slice(0, 4))
function moveMonth(offset: number) {
  const start = offset ? month.value : props.now
  month.value = new Date(start.getFullYear(), start.getMonth() + offset, 1)
  selected.value = offset ? '' : localDay(props.now)
}
function selectDate(date: Date) {
  const key = localDay(date)
  selected.value = selected.value === key ? '' : key
  if (date.getMonth() !== month.value.getMonth()) month.value = new Date(date.getFullYear(), date.getMonth(), 1)
}
</script>

<template>
  <aside aria-label="投递和面试日程" class="agenda">
    <header>
      <h2>求职日历</h2>
      <button class="today-link" @click="moveMonth(0)">今天</button>
    </header>
    <div class="month">
      <strong aria-live="polite">{{ month.getFullYear() }} 年 {{ month.getMonth() + 1 }} 月</strong>
      <button aria-label="上个月" @click="moveMonth(-1)">‹</button>
      <button aria-label="下个月" @click="moveMonth(1)">›</button>
    </div>
    <div class="grid">
      <span v-for="day in '一二三四五六日'" :key="day">{{ day }}</span>
      <button v-for="date in dates" :key="localDay(date)" type="button" :aria-pressed="selected === localDay(date)"
        :aria-current="localDay(date) === localDay(now) ? 'date' : undefined"
        :class="{ adjacent: date.getMonth() !== month.getMonth(), scheduled: byDay.has(localDay(date)) }"
        :aria-label="dayLabel(date) + '，' + (byDay.get(localDay(date))?.length ?? 0) + ' 项日程'" @click="selectDate(date)">
        {{ date.getDate() }}
      </button>
    </div>
    <div class="events-heading">
      <h3 aria-live="polite">{{ selected ? dayLabel(new Date(selected + 'T12:00')) + ' · 日程' : '即将到来' }}</h3>
      <button v-if="selected" @click="selected = ''">查看近期</button>
    </div>
    <div v-if="visible.length" class="events">
      <button v-for="entry in visible" :key="entry.id" class="event" @click="emit('edit', entry)">
        <time :datetime="entry.nextAt">{{ dayLabel(new Date(entry.nextAt)) }} {{ new Date(entry.nextAt).toLocaleTimeString('zh-CN', { hour: '2-digit', minute: '2-digit', hour12: false }) }} · {{ appointmentTitle(entry.stage) }}</time>
        <strong>{{ entry.company }} · {{ entry.position }}</strong>
      </button>
    </div>
    <p v-else>{{ selected ? '当天暂无安排' : '暂无即将到来的日程' }}</p>
    <button v-if="selected" class="day-add" @click="emit('add', selected)">添加当天安排</button>
    <footer v-if="upcoming.length">
      <button class="export" @click="downloadCalendar(upcoming)">导出 {{ upcoming.length }} 项未来日程 (.ics)</button>
      <small>导入日历后可提前 30 分钟提醒。日程有变动时请重新导出。</small>
    </footer>
  </aside>
</template>

<style scoped>
.agenda { background: white; border: 1px solid var(--line); border-radius: 18px; padding: 22px 24px 24px; min-width: 0; }
header, .month, .events-heading { display: flex; align-items: center; gap: 6px; }
header, .events-heading { justify-content: space-between; }
.month { margin: 16px 0 7px; font-variant-numeric: tabular-nums; }
.month strong { margin-right: auto; font-size: 15px; }
h2, h3 { margin: 0; font-size: 18px; }
h3 { font-size: 15px; }
button { border: 0; border-radius: 8px; background: transparent; font-size: 13px; color: var(--accent); min-height: 32px; }
button:hover { background: var(--wash); }
.month button { font: 22px/1 system-ui; width: 32px; color: var(--jh-ink); }
.today-link { background: var(--wash); padding: 4px 13px; }
.grid { display: grid; grid-template-columns: repeat(7, 1fr); gap: 3px; text-align: center; }
.grid span { font-size: 12px; line-height: 32px; color: var(--jh-muted); }
.grid button { position: relative; color: var(--jh-ink); min-width: 0; padding: 0; height: 35px; font-variant-numeric: tabular-nums; }
.grid button.adjacent { color: #8293aa; }
.grid button[aria-current=date] { box-shadow: inset 0 0 0 1px var(--accent); color: var(--accent); font-weight: 700; }
.grid button[aria-pressed=true] { background: var(--accent); color: white; }
.scheduled:after { content: ''; width: 4px; height: 4px; border-radius: 50%; background: #2362cb; position: absolute; left: calc(50% - 2px); bottom: 3px; }
.scheduled[aria-pressed=true]:after { background: white; }
.events-heading { margin-top: 18px; padding-top: 16px; border-top: 1px solid var(--line); min-height: 46px; }
.events { display: grid; gap: 8px; margin-top: 10px; }
.event { display: grid; gap: 5px; padding: 10px 12px; background: #f4f7fc; text-align: left; line-height: 1.5; }
.event strong { color: var(--jh-ink); overflow-wrap: anywhere; font-weight: 600; }
.event time { font-size: 12px; }
p, small { font-size: 13px; color: var(--jh-muted); margin: 9px 0 0; }
.day-add { margin-top: 6px; }
footer { margin-top: 18px; }
.export { width: 100%; border: 1px solid #c4d4e9; font-weight: 550; padding: 9px; }
small { display: block; font-size: 12px; line-height: 1.6; }
</style>
