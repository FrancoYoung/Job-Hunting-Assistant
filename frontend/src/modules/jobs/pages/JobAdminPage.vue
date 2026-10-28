<script setup lang="ts">
import { onMounted, ref } from 'vue'
import * as api from '../api/business'
import PostingEditor from '../components/PostingEditor.vue'
import JobsNavigation from '../components/JobsNavigation.vue'
import CampusCollectionPanel from '../components/CampusCollectionPanel.vue'
import { useJobsAvailability } from '../model/useJobsAvailability'
const { capabilities, checking, availabilityError, isAdmin, refreshAvailability } = useJobsAvailability()
const statusLabels: Record<string, string> = { DRAFT: '草稿', PUBLISHED: '已发布', ACTIVE: '招聘中', EXPIRED: '已过期', RECHECK: '待重新核验', ARCHIVED: '已归档', SUCCEEDED: '采集成功', FAILED: '采集失败', PARTIAL: '部分成功', RUNNING: '采集中' }
const kind = ref<api.Kind>('profiles'), entries = ref<api.Resource<api.Posting>[]>([]), categories = ref<api.Resource<api.Category>[]>([]), directions = ref<api.Resource<api.Posting>[]>([])
const editing = ref<api.Resource<api.Posting> | undefined>(), form = ref<api.Posting | null>(null), busy = ref(false), error = ref(''), info = ref(''), page = ref(1), total = ref(0)
const categoryName = ref(''), parentId = ref(''), categoryEdit = ref<api.Resource<api.Category> | undefined>(), runs = ref<api.Resource<api.Run>[]>([])
async function action(work: () => Promise<void>) { busy.value = true; error.value = ''; info.value = ''; try { await work() } catch (e) { error.value = api.messageOf(e) } finally { busy.value = false } }
async function load() {
  const results = await Promise.all([api.listPostings(kind.value, { page: String(page.value), size: '20' }, true), api.categories(), api.listPostings('profiles', { size: '100' })])
  entries.value = results[0].items; total.value = results[0].total; categories.value = results[1]; directions.value = results[2].items
}
async function changeKind(value: api.Kind) { kind.value = value; page.value = 1; form.value = null; await action(load) }
function edit(entry?: api.Resource<api.Posting>) { editing.value = entry; form.value = entry ? JSON.parse(JSON.stringify(entry.value)) : api.emptyPosting() }
async function save(value: api.Posting) { await action(async () => { await api.savePosting(kind.value, value, editing.value); form.value = null; await load(); info.value = '岗位已保存' }) }
async function archive(entry: api.Resource<api.Posting>) { await action(async () => { await api.archivePosting(kind.value, entry); await load(); info.value = '岗位已归档，历史快照保持不变' }) }
async function saveCategory() { await action(async () => { await api.saveCategory({ name: categoryName.value, parentId: parentId.value }, categoryEdit.value); categoryName.value = ''; parentId.value = ''; categoryEdit.value = undefined; await load() }) }
function editCategory(c: api.Resource<api.Category>) { categoryEdit.value = c; categoryName.value = c.value.name; parentId.value = c.value.parentId }
async function deleteCategory(c: api.Resource<api.Category>) { await action(async () => { await api.deleteCategory(c); await load() }) }
async function collect() {
  if (!capabilities.value?.sourceConfigured) return
  await action(async () => {
    const run = await api.collect()
    const summary = '采集状态：' + (statusLabels[run.value.status] || run.value.status) + '；新增 ' + run.value.created + ' 条，跳过 ' + run.value.skipped + ' 条。'
    if (run.value.status === 'FAILED' || run.value.status === 'PARTIAL') error.value = summary + run.value.errorCode
    else info.value = summary + '新职位仍是草稿，请核对后发布。'
    runs.value = await api.collectionRuns(); await load()
  })
}
async function refreshRuns() { await action(async () => { runs.value = await api.collectionRuns() }) }
async function seed() { await action(async () => { const result = await api.seedCatalog(); await load(); info.value = '已添加 ' + result.created + ' 个方向草稿，请核对后发布。' }) }
onMounted(() => action(load))
</script>
<template>
  <h1>岗位数据管理</h1><p>管理岗位分类、能力画像和招聘职位。官方实习／校招可一键更新；手工录入和自定义来源请核对后发布。</p>
  <JobsNavigation :admin="isAdmin" />
  <CampusCollectionPanel @updated="action(load)" />
  <ol class="flow"><li>添加岗位分类，或使用“添加常见方向草稿”建立初始画像</li><li>编辑画像，核对要求后将状态改为“发布”并保存，学生才能看到</li><li>手工录入公司职位，关联已发布方向并填写有效期，再发布到职位列表</li></ol>
  <p>岗位方向描述通用能力；招聘职位对应具体公司。草稿和归档记录不会出现在学生列表。</p>
  <p v-if="error" role="alert">{{ error }}</p><p v-if="info" role="status">{{ info }}</p><p v-if="busy" role="status">正在处理…</p>
  <details><summary>岗位分类管理</summary><form @submit.prevent="saveCategory"><label>分类名称<input v-model="categoryName" required maxlength="80" :disabled="busy"></label><label>上级分类<select v-model="parentId" :disabled="busy"><option value="">根分类</option><option v-for="c in categories.filter(c => !c.value.parentId && c.id !== categoryEdit?.id)" :key="c.id" :value="c.id">{{ c.value.name }}</option></select></label><button :disabled="busy">{{ categoryEdit ? '保存修改' : '新增分类' }}</button></form>
    <ul><li v-for="c in categories" :key="c.id">{{ c.value.name }} <button :disabled="busy" @click="editCategory(c)">编辑</button> <button :disabled="busy" @click="deleteCategory(c)">删除</button></li></ul>
  </details>
  <nav><button :disabled="busy" @click="changeKind('profiles')">岗位画像</button><button :disabled="busy" @click="changeKind('recruitments')">招聘职位</button><button :disabled="busy" @click="edit()">新增{{ kind === 'profiles' ? '画像' : '职位' }}</button><button :disabled="busy" @click="seed">添加常见方向草稿</button></nav>
  <PostingEditor v-if="form" :value="form" :mode="kind" :categories="categories" :directions="directions" :busy="busy" @save="save" @cancel="form = null" />
  <ul class="entries"><li v-for="entry in entries" :key="entry.id"><div><strong>{{ entry.value.title }}</strong><p>{{ entry.value.company }} · {{ statusLabels[entry.value.status] || entry.value.status }} · 修订 {{ entry.revision }}</p></div><div><button :disabled="busy" @click="edit(entry)">编辑</button><button :disabled="busy || entry.value.status === 'ARCHIVED'" @click="archive(entry)">归档</button></div></li></ul>
  <p v-if="!entries.length && !busy && !error">暂无记录，可以先新增岗位分类和画像。</p>
  <nav><button :disabled="busy || page <= 1" @click="page--; action(load)">上一页</button><span>第 {{ page }} 页 · 共 {{ total }} 条</span><button :disabled="busy || page * 20 >= total" @click="page++; action(load)">下一页</button></nav>
  <details><summary>自定义 JSON 来源采集（可选）</summary>
    <p v-if="checking">正在检查采集配置…</p><p v-else-if="availabilityError" role="alert">{{ availabilityError }}</p>
    <p v-else>{{ capabilities?.sourceConfigured ? '采集来源已配置，采集后请审核草稿再发布。' : '采集来源尚未配置。请先手工新增招聘职位；配置来源后刷新功能状态。' }}</p>
    <button :disabled="busy || checking || !capabilities?.sourceConfigured" @click="collect">执行一次采集</button>
    <button :disabled="busy || checking" @click="refreshAvailability">刷新功能状态</button><button :disabled="busy" @click="refreshRuns">刷新记录</button>
    <ul><li v-for="run in runs" :key="run.id">{{ new Date(run.value.startedAt).toLocaleString() }} · {{ run.value.source }} · {{ statusLabels[run.value.status] || run.value.status }} · 新增 {{ run.value.created }} · {{ run.value.errorCode }}</li></ul>
  </details>
</template>
<style scoped>
.flow { line-height: 1.9; padding-left: 24px; }
nav, form { display: flex; flex-wrap: wrap; gap: 12px; align-items: center; margin: 20px 0; } label { display: grid; gap: 5px; } input, select, button { font: inherit; border: 1px solid #aac4b8; border-radius: 6px; padding: 8px 12px; background: white; }
button { cursor: pointer; margin-right: 6px; } button:disabled { opacity: .5; cursor: default; } summary { cursor: pointer; padding: 12px 0; }
.entries { list-style: none; padding: 0; } .entries li { display: flex; justify-content: space-between; flex-wrap: wrap; gap: 12px; align-items: center; padding: 18px; margin: 10px 0; background: white; border: 1px solid #d1e0d8; border-radius: 10px; } [role="alert"] { color: #a03333; }
</style>
