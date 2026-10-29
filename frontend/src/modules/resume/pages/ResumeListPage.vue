<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { useAccountSession } from '@/modules/account'
import { errorMessage, operationId, workspaceApi, type ResumeSummary } from '../api/workspace'
import '../resume.css'
const router = useRouter(), session = useAccountSession()
const rows = ref<ResumeSummary[]>([]), loading = ref(false), busy = ref(false), error = ref(''), notice = ref(''), title = ref('我的简历')
const action = ref<{ row: ResumeSummary; kind: 'rename' | 'copy' | 'delete'; title: string } | null>(null)
let generation = 0
const pending = new Map<string, { signature: string; id: string }>()
function operation(key: string, signature: string) {
  if (pending.get(key)?.signature !== signature) pending.set(key, { signature, id: operationId() })
  return pending.get(key)!.id
}
async function load() {
  const ticket = ++generation; loading.value = true; error.value = ''
  try { const list = await workspaceApi.list(); if (ticket === generation) rows.value = list }
  catch (cause) { if (ticket === generation) error.value = errorMessage(cause) }
  finally { if (ticket === generation) loading.value = false }
}
async function create() {
  if (!title.value.trim() || busy.value) return
  const ticket = generation; busy.value = true; error.value = ''
  try {
    const result = await workspaceApi.create(title.value, operation('create', title.value))
    if (ticket !== generation) return
    pending.delete('create'); await router.push({ path: '/resumes/editor', query: { id: result.resumeId } })
  } catch (cause) { if (ticket === generation) error.value = errorMessage(cause) }
  finally { if (ticket === generation) busy.value = false }
}
function begin(row: ResumeSummary, kind: 'rename' | 'copy' | 'delete') { action.value = { row, kind, title: kind === 'copy' ? `${row.title}（副本）`.slice(0, 160) : row.title }; error.value = ''; notice.value = '' }
async function apply() {
  const value = action.value
  if (!value || busy.value || (value.kind !== 'delete' && !value.title.trim())) return
  const ticket = generation, key = `${value.kind}:${value.row.resumeId}`
  const op = operation(key, JSON.stringify(value)); busy.value = true; error.value = ''
  try {
    if (value.kind === 'rename') await workspaceApi.rename(value.row.resumeId, value.title, op)
    else if (value.kind === 'copy') await workspaceApi.copy(value.row, value.title, op)
    else await workspaceApi.delete(value.row, op)
    if (ticket !== generation) return
    pending.delete(key); action.value = null
    notice.value = value.kind === 'copy' ? '已创建独立副本，仅复制所选当前内容。' : value.kind === 'delete' ? '简历及其历史已删除。' : '名称已更新。'
    await load()
  } catch (cause) { if (ticket === generation) error.value = errorMessage(cause) }
  finally { busy.value = false }
}
function date(value: string) { return new Date(value).toLocaleString('zh-CN', { month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit' }) }
function clear() { generation++; rows.value = []; action.value = null; pending.clear(); title.value = '我的简历'; error.value = ''; notice.value = ''; busy.value = false; loading.value = false }
watch(session.epoch, clear, { flush: 'sync' })
onMounted(load)
onBeforeUnmount(clear)
</script>
<template>
  <div class="resume-workspace">
    <header class="resume-page-heading"><div><p class="resume-kicker">我的求职材料</p><h1>我的简历</h1><p class="resume-description">整理经历，保存每次修改，再生成一页清晰的 PDF。</p></div><button class="resume-secondary" :disabled="loading || busy" @click="load">刷新列表</button></header>
    <form class="resume-card resume-create" @submit.prevent="create"><label>新简历名称<input v-model="title" aria-label="新简历名称" maxlength="160" required /></label><button class="resume-primary" :disabled="busy || !title.trim()">新建空简历</button></form>
    <p v-if="error" role="alert" class="resume-error">{{ error }}</p><p v-if="notice" role="status" class="resume-success">{{ notice }}</p>
    <p v-if="loading" class="resume-hint" role="status">正在读取你的简历…</p>
    <div v-else-if="!rows.length" class="resume-empty"><h2>从一份空简历开始</h2><p>先填写基本信息与经历，再保存并生成 PDF。</p></div>
    <div v-else class="resume-list">
      <article v-for="row in rows" :key="row.resumeId" class="resume-card">
        <div class="resume-section-heading"><h2>{{ row.title }}</h2><span class="resume-pill">{{ row.currentVersionId ? '已保存正文' : '空草稿' }}</span></div>
        <p class="resume-hint">更新于 {{ date(row.updatedAt) }}</p>
        <div class="resume-inline-actions"><RouterLink class="resume-link-button" :to="{ path: '/resumes/editor', query: { id: row.resumeId } }">编辑</RouterLink><RouterLink class="resume-link-button" :to="{ path: '/resumes/versions', query: { id: row.resumeId } }">历史版本</RouterLink><button class="resume-small" :disabled="busy" @click="begin(row, 'rename')">重命名</button><button class="resume-small" :disabled="busy" @click="begin(row, 'copy')">复制</button><button class="resume-small danger" :disabled="busy" @click="begin(row, 'delete')">删除</button></div>
        <form v-if="action?.row.resumeId === row.resumeId" @submit.prevent="apply">
          <p v-if="action.kind === 'delete'" class="resume-note">将删除整份简历、所有历史及导出文件。此操作不能在页面中撤销。</p>
          <label v-else style="margin-top: 16px">{{ action.kind === 'copy' ? '副本名称' : '新的名称' }}<input v-model="action.title" :aria-label="action.kind === 'copy' ? '副本名称' : '新的名称'" maxlength="160" required /></label>
          <div class="resume-inline-actions"><button :class="action.kind === 'delete' ? 'resume-secondary danger' : 'resume-primary'" :disabled="busy">{{ busy ? '处理中…' : action.kind === 'delete' ? '确认删除整份简历' : '确认' }}</button><button type="button" class="resume-small" :disabled="busy" @click="action = null">取消</button></div>
        </form>
      </article>
    </div>
  </div>
</template>
