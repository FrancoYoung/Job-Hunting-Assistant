<script setup lang="ts">
import { ref, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import * as api from '../api/business'
import PostingEditor from '../components/PostingEditor.vue'
const route = useRoute(), router = useRouter()
const raw = ref(''), draft = ref<api.Resource<api.Draft> | null>(null), busy = ref(false), error = ref(''), snapshotId = ref('')
async function action(work: () => Promise<void>) { busy.value = true; error.value = ''; try { await work() } catch (e) { error.value = api.messageOf(e) } finally { busy.value = false } }
async function create() { await action(async () => { draft.value = await api.createJd(raw.value); snapshotId.value = ''; await router.replace({ query: { analysis: draft.value.id } }) }) }
async function parse() { await action(async () => { if (draft.value) { draft.value = await api.parseJd(draft.value); snapshotId.value = '' } }) }
async function confirm(value: api.Posting) { await action(async () => { if (draft.value) { draft.value = await api.confirmJd(draft.value, value); snapshotId.value = '' } }) }
async function select() { await action(async () => { if (draft.value) snapshotId.value = (await api.selectTarget('JD', draft.value.id, draft.value.revision)).id }) }
onMounted(() => { if (typeof route.query.analysis === 'string') void action(async () => { draft.value = await api.getJd(route.query.analysis as string) }) })
</script>
<template>
  <h1>JD 分析与核对</h1><p>粘贴岗位描述，提取核心与加分要求；确认前可以修改，未说明的条件保持留空。</p>
  <form @submit.prevent="create"><label for="raw-jd">岗位描述原文</label><textarea id="raw-jd" v-model="raw" required minlength="10" maxlength="15000" rows="8" :disabled="busy"></textarea><button :disabled="busy">创建新的分析</button></form>
  <p v-if="error" role="alert">{{ error }}</p><p v-if="busy" role="status">正在处理，请稍候…</p>
  <section v-if="draft"><h2>{{ draft.value.status === 'CONFIRMED' ? '已确认岗位要求' : '待核对的岗位要求' }}</h2>
    <p v-if="draft.value.status === 'FAILED'" role="alert">AI 未完成解析（{{ draft.value.errorCode }}）。原文已保留，可以重试或手工填写下方要求。</p>
    <button :disabled="busy" @click="parse">使用 AI 提取／重新提取</button>
    <PostingEditor :value="draft.value.candidate" mode="jd" :busy="busy" @save="confirm" @cancel="draft = null" />
    <button v-if="draft.value.status === 'CONFIRMED'" :disabled="busy" @click="select">选为简历目标</button>
    <p v-if="snapshotId" role="status">已保存目标快照：<code>{{ snapshotId }}</code>。简历模块可据此取得已确认目标。</p>
  </section>
</template>
<style scoped>
textarea { display: block; box-sizing: border-box; width: 100%; padding: 12px; margin: 10px 0; border: 1px solid #acc5ba; border-radius: 8px; font: inherit; }
button { padding: 10px 16px; border: 1px solid #7ca38f; border-radius: 6px; background: #f0f7f3; color: #234c3b; cursor: pointer; } button:disabled { opacity: .5; }
[role="alert"] { color: #a03333; } code { overflow-wrap: anywhere; }
</style>
