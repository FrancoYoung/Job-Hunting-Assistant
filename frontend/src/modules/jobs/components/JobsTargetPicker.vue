<script setup lang="ts">
import { ref, watch } from 'vue'
import { useAccountSession } from '@/modules/account'
import { getTargetDetails, listPostings, selectTarget, type Posting, type Resource } from '../api/business'
import type { JobTargetDetails } from '../api/types'
const props = defineProps<{ targetId?: string; disabled?: boolean }>()
const emit = defineEmits<{ select: [value: JobTargetDetails | null] }>()
const account = useAccountSession()
const keyword = ref(''), busy = ref(false), error = ref(''), page = ref(1), total = ref(0)
const items = ref<Resource<Posting>[]>([]), target = ref<JobTargetDetails | null>(null)
let serial = 0
async function search(next = 1) {
  const epoch = account.epoch.value, run = ++serial
  busy.value = true; error.value = ''
  try {
    const result = await listPostings('recruitments', { keyword: keyword.value.trim(), page: String(next), size: '6' })
    if (epoch !== account.epoch.value || run !== serial) return
    items.value = result.items; total.value = result.total; page.value = next
  } catch (e) { if (run === serial) error.value = e instanceof Error ? e.message : '职位读取失败' }
  finally { if (run === serial) busy.value = false }
}
async function choose(item: Resource<Posting>) {
  const epoch = account.epoch.value, run = ++serial
  busy.value = true; error.value = ''
  try {
    const saved = await selectTarget('RECRUITMENT', item.id, item.revision)
    const value = await getTargetDetails(saved.id)
    if (epoch !== account.epoch.value || run !== serial) return
    target.value = value; emit('select', value)
  } catch (e) { if (run === serial) error.value = e instanceof Error ? e.message : '选择职位失败' }
  finally { if (run === serial) busy.value = false }
}
watch(() => props.targetId, async id => {
  const run = ++serial, epoch = account.epoch.value; target.value = null; error.value = ''
  if (!id) return
  busy.value = true
  try { const value = await getTargetDetails(id); if (run === serial && epoch === account.epoch.value) target.value = value }
  catch (e) { if (run === serial) error.value = e instanceof Error ? e.message : '目标读取失败' }
  finally { if (run === serial) busy.value = false }
}, { immediate: true })
watch(account.epoch, () => { serial++; target.value = null; items.value = []; error.value = ''; busy.value = false })
</script>
<template>
  <section class="target-picker" aria-label="目标公司与岗位">
    <div v-if="target" class="selected"><span class="tag">目标岗位</span><strong>{{ target.company || '公司未说明' }} · {{ target.target.title }}</strong>
      <p>{{ target.target.coreRequirements.slice(0, 3).join(' / ') || '尚无核心要求，请先核对 JD。' }}</p>
      <details><summary>岗位要求与来源</summary><ul><li v-for="requirement in target.target.coreRequirements" :key="requirement">{{ requirement }}</li></ul><p class="raw">{{ target.rawJd }}</p><a v-if="/^https:\/\//i.test(target.sourceUrl)" :href="target.sourceUrl" target="_blank" rel="noopener noreferrer">查看岗位来源</a><small v-if="target.retrievedAt">核验时间：{{ new Date(target.retrievedAt).toLocaleString('zh-CN') }}</small></details>
      <button type="button" :disabled="disabled || busy" @click="target = null; emit('select', null)">清除目标</button>
    </div>
    <details :open="!target">
      <summary>{{ target ? '更换公司岗位' : '选择目标公司与具体岗位' }}</summary>
      <fieldset :disabled="disabled || busy"><div class="search"><label>公司或岗位关键词<input v-model="keyword" maxlength="200" placeholder="例如：网易、前端实习" @keydown.enter.prevent="search(1)"></label><button type="button" @click="search(1)">搜索职位</button></div>
      <ul class="results"><li v-for="item in items" :key="item.id"><div><strong>{{ item.value.title }}</strong><small>{{ item.value.company }} · {{ item.value.conditions.city || '城市未说明' }}</small></div><button type="button" @click="choose(item)">选择</button></li></ul>
      <p v-if="!busy && total === 0 && items.length === 0">搜索公司名称查看具体职位；也可粘贴 JD 并核对后设为目标。</p>
      <div v-if="total > 6" class="pagination"><button type="button" :disabled="page === 1" @click="search(page - 1)">上一页</button><span>{{ page }} / {{ Math.ceil(total / 6) }}</span><button type="button" :disabled="page * 6 >= total" @click="search(page + 1)">下一页</button></div>
      </fieldset><RouterLink to="/jobs/jd">粘贴并核对岗位 JD →</RouterLink>
    </details>
    <p v-if="busy" role="status">正在读取岗位…</p><p v-if="error" class="error" role="alert">{{ error }}</p>
  </section>
</template>
<style scoped>
.target-picker{border:1px solid #dce6e0;background:#f8faf8;border-radius:12px;padding:18px;color:#294737}summary{cursor:pointer;font-weight:600}details+details{margin-top:16px}.selected strong{display:block;margin:8px 0}.selected p,.raw{line-height:1.7;font-size:13px}.raw{white-space:pre-wrap;max-height:220px;overflow:auto}.tag{font-size:11px;color:#557560;letter-spacing:1px}.search{display:flex;align-items:end;gap:10px;margin:16px 0}label{flex:1;font-size:13px}input{display:block;box-sizing:border-box;width:100%;margin-top:6px;padding:10px;border:1px solid #bfcfc4;border-radius:6px;font:inherit}button{border:1px solid #b7cbbf;border-radius:6px;padding:9px 12px;background:white;color:#294f3a;cursor:pointer;white-space:nowrap;font:inherit;font-size:13px}button:disabled{opacity:.5;cursor:default}fieldset{border:0;padding:0;margin:0;min-width:0}.results{padding:0;list-style:none}.results li{display:flex;justify-content:space-between;gap:12px;align-items:center;border-top:1px solid #e0e8e2;padding:12px 0}small{display:block;margin-top:5px;color:#657a6d;font-size:12px}.pagination{display:flex;gap:12px;align-items:center;margin-bottom:16px}a{color:#2b6448;font-size:13px}.error{color:#a33333;font-size:13px}@media(max-width:520px){.search{align-items:stretch;flex-direction:column}}
</style>
