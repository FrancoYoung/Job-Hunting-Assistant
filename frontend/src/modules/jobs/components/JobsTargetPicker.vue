<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useAccountSession } from '@/modules/account'
import { getTargetDetails, listPostings, listTargetSnapshots, selectTarget, type Posting, type Resource, type Snapshot } from '../api/business'
import type { JobTargetDetails } from '../api/types'
const props = defineProps<{ targetId?: string; details?: JobTargetDetails | null; disabled?: boolean }>()
const emit = defineEmits<{ select: [value: JobTargetDetails | null]; selecting: [value: boolean] }>()
const account = useAccountSession()
const keyword = ref(''), searching = ref(false), selecting = ref(false), error = ref(''), page = ref(1), total = ref(0)
const items = ref<Resource<Posting>[]>([]), savedTargets = ref<Resource<Snapshot>[]>([]), target = ref<JobTargetDetails | null>(null)
const busy = computed(() => searching.value || selecting.value)
let searchRun = 0, selectionRun = 0, savedRun = 0
async function loadSavedTargets() {
  const run = ++savedRun, epoch = account.epoch.value
  if (!account.isAuthenticated.value) { savedTargets.value = []; return }
  try {
    const result = await listTargetSnapshots()
    if (run === savedRun && epoch === account.epoch.value) savedTargets.value = result
  } catch { /* Saved targets are optional. Keep search usable. */ }
}
async function search(next = 1) {
  const epoch = account.epoch.value, run = ++searchRun
  searching.value = true; error.value = ''
  try {
    const result = await listPostings('recruitments', { keyword: keyword.value.trim(), page: String(next), size: '6' })
    if (epoch !== account.epoch.value || run !== searchRun) return
    items.value = result.items; total.value = result.total; page.value = next
  } catch (e) { if (run === searchRun) error.value = e instanceof Error ? e.message : '职位读取失败' }
  finally { if (run === searchRun) searching.value = false }
}
async function resolveTarget(id: string, notify: boolean, posting?: Resource<Posting>) {
  const epoch = account.epoch.value, run = ++selectionRun
  const active = () => run === selectionRun && epoch === account.epoch.value
  selecting.value = true; error.value = ''
  if (notify) emit('selecting', true)
  try {
    if (posting) {
      const saved = await selectTarget('RECRUITMENT', posting.id, posting.revision)
      if (!active()) return
      id = saved.id
    }
    const value = await getTargetDetails(id)
    if (!active()) return
    target.value = value
    if (notify) emit('select', value)
    if (posting) void loadSavedTargets()
  } catch (e) { if (active()) error.value = e instanceof Error ? e.message : '目标读取失败' }
  finally {
    if (active()) {
      selecting.value = false
      if (notify) emit('selecting', false)
    }
  }
}
watch([() => props.targetId, () => props.details], ([id, details]) => {
  selectionRun++
  if (selecting.value) emit('selecting', false)
  selecting.value = false; error.value = ''
  target.value = id && details?.target.targetId === id ? details : null
  if (id && !target.value) void resolveTarget(id, false)
}, { immediate: true })
watch(account.epoch, () => {
  searchRun++; savedRun++; selectionRun++
  target.value = null; items.value = []; savedTargets.value = []; error.value = ''; searching.value = false
  keyword.value = ''; page.value = 1; total.value = 0; selecting.value = false
  void loadSavedTargets(); void search()
})
onMounted(() => { void loadSavedTargets(); void search() })
onBeforeUnmount(() => { searchRun++; savedRun++; selectionRun++ })
</script>
<template>
  <section class="target-picker" aria-label="目标公司与岗位">
    <div v-if="target" class="selected"><span class="tag">目标岗位</span><strong>{{ target.company || '自定义岗位' }} · {{ target.target.title }}</strong>
      <p>{{ target.target.coreRequirements.slice(0, 3).join(' / ') || '尚无核心要求，请先核对 JD。' }}</p>
      <details><summary>岗位要求与来源</summary><ul><li v-for="requirement in target.target.coreRequirements" :key="requirement">{{ requirement }}</li></ul><p class="raw">{{ target.rawJd }}</p><a v-if="/^https:\/\//i.test(target.sourceUrl)" :href="target.sourceUrl" target="_blank" rel="noopener noreferrer">查看岗位来源</a><small v-if="target.retrievedAt">核验时间：{{ new Date(target.retrievedAt).toLocaleString('zh-CN') }}</small></details>
      <button type="button" :disabled="disabled || busy" @click="target = null; emit('select', null)">清除目标</button>
    </div>
    <details :open="!target">
      <summary>{{ target ? '更换目标岗位' : '选择目标公司与具体岗位' }}</summary>
      <fieldset :disabled="disabled || busy">
        <div v-if="savedTargets.length" class="saved-targets">
          <span class="saved-label">已保存的目标岗位与自定义 JD</span>
          <ul class="results">
            <li v-for="snap in savedTargets.slice(0, 4)" :key="snap.id">
              <div><strong>{{ snap.value.target.title }}</strong><small>{{ snap.value.target.company || (snap.value.sourceType === 'JD' ? '自定义粘贴 JD' : '岗位目标') }}</small></div>
              <button type="button" @click="resolveTarget(snap.id, true)">选用</button>
            </li>
          </ul>
        </div>
        <div class="search"><label>搜索在招职位<input v-model="keyword" maxlength="200" placeholder="例如：网易、前端实习" @keydown.enter.prevent="search(1)"></label><button type="button" @click="search(1)">搜索</button></div>
        <ul class="results"><li v-for="item in items" :key="item.id"><div><strong>{{ item.value.title }}</strong><small>{{ item.value.company }} · {{ item.value.conditions.city || '城市未说明' }}</small></div><button type="button" @click="resolveTarget('', true, item)">选择</button></li></ul>
        <p v-if="!busy && total === 0 && items.length === 0">搜索公司或职位名称，也可以去粘贴自己的岗位 JD。</p>
        <div v-if="total > 6" class="pagination"><button type="button" :disabled="page === 1" @click="search(page - 1)">上一页</button><span>{{ page }} / {{ Math.ceil(total / 6) }}</span><button type="button" :disabled="page * 6 >= total" @click="search(page + 1)">下一页</button></div>
      </fieldset><RouterLink to="/jobs/jd">粘贴并核对自定义岗位 JD →</RouterLink>
    </details>
    <p v-if="busy" role="status">正在读取岗位…</p><p v-if="error" class="error" role="alert">{{ error }}</p>
  </section>
</template>
<style scoped>
.target-picker{border:1px solid #cddff0;background:#f5faff;border-radius:12px;padding:16px;color:#173352}summary{cursor:pointer;font-weight:600;color:#1b51c8}details+details{margin-top:14px}.selected strong{display:block;margin:6px 0}.selected p,.raw{line-height:1.7;font-size:13px}.raw{white-space:pre-wrap;max-height:220px;overflow:auto}.tag,.saved-label{display:inline-block;font-size:11px;color:#3d6290;letter-spacing:.6px;font-weight:600}.saved-targets{margin-top:12px;padding-bottom:8px;border-bottom:1px solid #d6e4f2}.search{display:flex;align-items:end;gap:10px;margin:14px 0}label{min-width:0;flex:1;font-size:13px;color:#334e6b}input{display:block;box-sizing:border-box;width:100%;margin-top:6px;padding:9px 10px;border:1px solid #bdd1e6;border-radius:8px;font:inherit;background:#fff;color:#173352}button{border:1px solid #b8cfe7;border-radius:8px;padding:8px 12px;background:white;color:#1b51c8;cursor:pointer;white-space:nowrap;font:inherit;font-size:13px}button:hover:not(:disabled){background:#eaf3ff}button:disabled{opacity:.5;cursor:default}fieldset{border:0;padding:0;margin:0;min-width:0}.results{padding:0;margin:6px 0 0;list-style:none}.results li>div{min-width:0;overflow-wrap:anywhere}.results li{display:flex;justify-content:space-between;gap:12px;align-items:center;border-top:1px solid #dce7f2;padding:10px 0}small{display:block;margin-top:4px;color:#546c86;font-size:12px}.pagination{display:flex;gap:12px;align-items:center;margin-bottom:14px;font-size:12px;color:#546c86}a{color:#1b51c8;font-size:13px}.error{color:#a33333;font-size:13px}@media(max-width:520px){.search{align-items:stretch;flex-direction:column}}
</style>
