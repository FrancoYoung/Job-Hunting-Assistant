<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import * as api from '../api/business'
import { useCompanyCatalog } from '../model/companyCatalog'
import CompanyLogo from '../components/CompanyLogo.vue'
import CompanyDetailsDialog from '../components/CompanyDetailsDialog.vue'
const route = useRoute(), router = useRouter()
const directory = ref<HTMLElement | null>(null)
const { companies, loading, error, load, cancel } = useCompanyCatalog(api)
const keyword = ref(typeof route.query.keyword === 'string' ? route.query.keyword : '')
const searchTerm = computed(() => typeof route.query.keyword === 'string' ? route.query.keyword.trim().toLocaleLowerCase() : '')
const visible = computed(() => companies.value.filter(company => !searchTerm.value || company.name.toLocaleLowerCase().includes(searchTerm.value)))
const requested = computed(() => typeof route.query.company === 'string' ? route.query.company : '')
const selected = computed(() => companies.value.find(company => company.name === requested.value))
const tab = computed(() => route.query.tab === 'jobs' ? 'jobs' as const : 'intro' as const)
function openCompany(name: string) { void router.push({ path: '/jobs/recruitment', query: { ...route.query, company: name, tab: undefined } }) }
async function closeCompany() {
  const name = requested.value
  await router.replace({ path: '/jobs/recruitment', query: { ...route.query, company: undefined, tab: undefined } })
  await nextTick()
  const card = [...(directory.value?.querySelectorAll<HTMLButtonElement>('.company-card') ?? [])].find(button => button.dataset.company === name)
  const target = card ?? directory.value?.querySelector<HTMLInputElement>('#company-search')
  target?.focus()
}
function search() { void router.replace({ path: '/jobs/recruitment', query: { keyword: keyword.value.trim().slice(0, 100) || undefined } }) }
function reset() { keyword.value = ''; void router.replace('/jobs/recruitment') }
watch(() => route.query.keyword, value => { keyword.value = typeof value === 'string' ? value : '' })
onMounted(() => { void load() })
onBeforeUnmount(cancel)
</script>
<template>
  <section ref="directory" class="company-directory" aria-labelledby="company-directory-title">
    <div class="directory-toolbar"><div><h1 id="company-directory-title">公司</h1><p v-if="!loading && !error">{{ companies.length }} 家公司 · 来自本站已收录的招聘职位</p></div><form role="search" aria-label="搜索公司" @submit.prevent="search"><label class="directory-sr" for="company-search">公司名称</label><input id="company-search" v-model="keyword" maxlength="100" placeholder="搜索公司名称"><button class="company-search-button" type="submit">搜索</button></form></div>
    <div class="directory-controls"><p v-if="searchTerm && !loading && !error">找到 {{ visible.length }} 家公司 <button type="button" @click="reset">清除搜索</button></p><span v-else></span><button type="button" :disabled="loading" @click="load">{{ loading ? '正在刷新…' : '刷新列表' }}</button></div>
    <div v-if="error" class="directory-message" role="alert"><h2>公司列表加载失败</h2><p>{{ error }}</p><button type="button" @click="load">重新加载</button><RouterLink to="/jobs">前往职位页面</RouterLink></div>
    <div v-else-if="loading" class="directory-message" role="status">正在读取公司与招聘信息…</div>
    <template v-else><p v-if="requested && !selected" class="company-unavailable" role="status">该公司暂时没有可浏览的招聘职位。<button type="button" @click="closeCompany">返回公司列表</button></p><div v-if="!visible.length" class="directory-message" role="status"><h2>{{ searchTerm ? '没有找到该公司' : '暂时没有在招公司' }}</h2><p>{{ searchTerm ? '换个公司名称试试。' : '招聘职位发布后，对应公司会显示在这里。' }}</p><button v-if="searchTerm" type="button" @click="reset">清除搜索</button></div>
    <div v-else class="company-grid" aria-label="公司列表"><button v-for="company in visible" :key="company.name" class="company-card" type="button" :data-company="company.name" :aria-label="`查看${company.name}公司详情，${company.positions.length}个在招职位`" @click="openCompany(company.name)"><div class="company-card-identity"><CompanyLogo :brand="company.profile?.logo" :name="company.name" /><div class="company-card-name"><h2>{{ company.name }}</h2><div v-if="company.profile" class="company-card-tags"><span>{{ company.profile.listing }}</span><span :title="company.profile.industry">{{ company.profile.industry }}</span></div><p v-else>公司资料待补充</p></div></div><div class="company-card-job"><span>在招</span><strong :title="company.positions[0]?.value.title">{{ company.positions[0]?.value.title }}</strong><small>{{ company.positions.length }} 个职位</small></div></button></div>
    </template>
    <CompanyDetailsDialog v-if="selected && !loading && !error" :key="selected.name" :company="selected" :tab="tab" :return-to="route.fullPath" @close="closeCompany" @tab="value => router.replace({ path: '/jobs/recruitment', query: { ...route.query, tab: value === 'jobs' ? 'jobs' : undefined } })" />
  </section>
</template>
<style scoped>
.company-directory{color:#2c4236}.directory-toolbar{display:flex;align-items:center;justify-content:space-between;gap:28px;padding:4px 0 20px}.directory-toolbar h1{font-size:25px;line-height:1.5;letter-spacing:0;margin:0 0 5px}.directory-toolbar p{margin:0;font-size:13px;color:#627368}.directory-toolbar form{display:flex;gap:10px;width:min(430px,50%)}.directory-toolbar input{flex:1;min-width:0;padding:12px 14px;font:inherit;font-size:14px;border:1px solid #dbe6de;border-radius:8px;background:#fff;color:#2c4236}.company-search-button{padding:10px 22px;font-size:14px;border:0;background:#236c50;color:#fff;border-radius:8px}.directory-controls{display:flex;justify-content:space-between;align-items:center;gap:16px;min-height:34px;margin-bottom:16px;font-size:13px;color:#627368}.directory-controls p{margin:0}.directory-controls button{border:0;background:transparent;color:#466f58;font-size:13px;padding:5px}.company-grid{display:grid;grid-template-columns:repeat(4,minmax(0,1fr));gap:18px}.company-card{display:flex;flex-direction:column;min-width:0;padding:0;text-align:left;background:#fff;border:1px solid transparent;border-radius:12px;overflow:hidden;color:inherit;cursor:pointer;transition:border-color .15s,box-shadow .15s}.company-card:hover{border-color:#a7c8b6;box-shadow:0 5px 16px #23463709}.company-card-identity{display:flex;align-items:center;gap:14px;min-width:0;min-height:104px;padding:20px 18px}.company-card-name{min-width:0}.company-card h2{margin:0 0 10px;font-size:16px;font-weight:500;line-height:1.6;overflow-wrap:anywhere}.company-card-tags{display:flex;flex-wrap:wrap;gap:5px}.company-card-tags span{max-width:100%;font-size:12px;color:#627368;background:#f4f6f5;border-radius:3px;padding:3px 6px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}.company-card-name p{font-size:12px;color:#627368;margin:0}.company-card-job{display:flex;align-items:center;gap:9px;min-width:0;width:100%;margin-top:auto;padding:15px 18px;background:#fafcfb;font-size:12px;line-height:1.7}.company-card-job span,.company-card-job small{color:#627368;flex-shrink:0;font-size:12px}.company-card-job strong{min-width:0;flex:1;overflow:hidden;white-space:nowrap;text-overflow:ellipsis;color:#18734f;font-size:13px;font-weight:400}.directory-message{display:flex;align-items:center;justify-content:center;flex-direction:column;gap:14px;min-height:270px;padding:32px;background:#fff;border-radius:12px;text-align:center;font-size:14px}.directory-message h2{margin:0;font-size:20px}.directory-message p{margin:0;color:#627368}.directory-message button,.company-unavailable button{border:1px solid #ccdfd2;border-radius:7px;padding:8px 14px;background:#fff;color:#236c50;font-size:13px}.company-unavailable{padding:14px;background:#fff5e8;color:#775629;font-size:13px;border-radius:8px}.company-unavailable button{margin-left:12px}.directory-sr{position:absolute;width:1px;height:1px;overflow:hidden;clip-path:inset(50%);white-space:nowrap}.directory-toolbar input:focus{outline:2px solid #2d7b5d;outline-offset:2px}
@media(max-width:1200px){.company-grid{grid-template-columns:repeat(3,minmax(0,1fr))}}@media(max-width:900px){.company-grid{grid-template-columns:repeat(2,minmax(0,1fr))}.directory-toolbar{align-items:flex-start}.directory-toolbar form{width:50%}}@media(max-width:580px){.company-grid{grid-template-columns:1fr}.directory-toolbar{flex-direction:column;gap:18px}.directory-toolbar form{width:100%}.directory-toolbar h1{font-size:23px}.company-card-identity{min-height:100px}.company-card-job{padding-top:14px;padding-bottom:14px}}
</style>
