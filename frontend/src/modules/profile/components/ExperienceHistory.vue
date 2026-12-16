<script setup lang="ts">
import { computed, ref } from 'vue'
import { request } from '@/shared/api/http'
import { loadProfile } from '../api/client'
import type { Experience, ProfileDocument } from '../api/types'
import { moduleLabels } from '../domain/profile'

const props = defineProps<{ entries: Experience[] }>()
const emit = defineEmits<{ restore: [entries: Experience[]] }>()
const latest = ref(0)
const revision = ref(1)
const snapshot = ref<ProfileDocument>()
const error = ref('')
const busy = ref(false)
function comparable(entry?: Experience) {
  if (!entry) return ''
  return JSON.stringify([entry.module, entry.customModule, entry.title, entry.organization, entry.startDate,
    entry.endDate, entry.originalText, entry.confirmed, entry.mastery, entry.source.origin,
    entry.source.importId ?? null, entry.source.excerpt])
}
const changes = computed(() => {
  const before = new Map(props.entries.map(entry => [entry.factId, entry]))
  const after = new Map(snapshot.value?.experiences.map(entry => [entry.factId, entry]))
  return [...new Set([...before.keys(), ...after.keys()])].map(id => {
    const current = before.get(id)
    const past = after.get(id)
    return { id, current, past, action: !current ? '恢复' : !past ? '移除' : '修改' }
  }).filter(row => comparable(row.current) !== comparable(row.past))
})
async function preview(index?: number) {
  if (busy.value) return
  busy.value = true
  error.value = ''
  snapshot.value = undefined
  try {
    if (!index) {
      const current = await loadProfile()
      latest.value = current.revision
      index = latest.value - 1
    }
    if (index < 1 || index >= latest.value) return
    revision.value = index
    snapshot.value = await request<ProfileDocument>('/api/profile/history/' + index)
  } catch (cause) { error.value = cause instanceof Error ? cause.message : '历史版本暂时不可用。' }
  finally { busy.value = false }
}
function toggle(event: Event) {
  if ((event.target as HTMLDetailsElement).open) void preview()
}
function restore() {
  if (!snapshot.value || snapshot.value.revision !== revision.value || !changes.value.length) return
  if (window.confirm('用第 ' + revision.value + ' 版替换当前经历列表？联系方式和求职偏好将保留，保存后生成新版本。'))
    emit('restore', snapshot.value.experiences)
}
</script>
<template>
  <details @toggle="toggle">
    <summary>经历版本历史</summary>
    <p v-if="busy" role="status">正在读取版本…</p>
    <p v-if="error" role="alert">{{ error }}</p>
    <p v-else-if="!busy && latest < 2">保存多个账号版本后可查看差异。</p>
    <template v-if="latest > 1">
      <p>当前为第 {{ latest }} 版，仅对比和恢复经历列表。</p>
      <form @submit.prevent="preview(revision)">
        <input v-model.number="revision" aria-label="历史版本号" type="number" min="1" :max="latest-1" required>
        <button :disabled="busy">对比版本</button>
      </form>
      <template v-if="snapshot && revision === snapshot.revision">
        <p>恢复第 {{ revision }} 版将影响 {{ changes.length }} 条经历。</p>
        <div class="changes">
          <article v-for="row in changes" :key="row.id">
            <strong>{{ row.action }} · {{ row.past?.title || row.current?.title }}</strong>
            <template v-for="(entry,i) in [row.current,row.past]" :key="i">
              <p v-if="entry"><b>{{ i ? '历史' : '当前' }}</b> · {{ entry.customModule || moduleLabels[entry.module] }} · {{ entry.title }} {{ entry.organization }}
                <br>{{ entry.startDate }} {{ entry.endDate }} · {{ entry.confirmed ? '已确认' : '待核对' }}
                <br>{{ entry.mastery === 'MASTERED' ? '已掌握 · ' : entry.mastery === 'NOT_MASTERED' ? '未掌握 · ' : '' }}{{ entry.originalText }}</p>
            </template>
          </article>
        </div>
        <button :disabled="busy || !changes.length" @click="restore">恢复第 {{ revision }} 版经历</button>
      </template>
    </template>
  </details>
</template>
<style scoped>
details { background:#ffffffca; padding:18px; border-radius:16px; color:#23405e; }
summary { font-weight:600; cursor:pointer; }
form { display:flex; gap:8px; }
button,input { padding:8px 10px; background:#e6efff; color:#174cae; border:none; border-radius:9px; }
input { min-width:0; width:6em; background:white; border:1px solid #a7bcdb; }
button { cursor:pointer; }
button:disabled { opacity:.55; }
p { font-size:13px; white-space:pre-wrap; color:#506880; line-height:1.6; }
.changes { max-height:340px; overflow:auto; overflow-wrap:anywhere; }
article { padding:10px 0; border-top:1px solid #dbe6f4; }
</style>
