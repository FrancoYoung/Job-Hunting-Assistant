<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import '../jobsWorkspace.css'
import * as api from '../api/business'
import { useCompanyCatalog } from '../model/companyCatalog'
import CompanyLogo from '../components/CompanyLogo.vue'
import CompanyDetailsDialog from '../components/CompanyDetailsDialog.vue'

const route = useRoute()
const router = useRouter()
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
  <section ref="directory" class="jobs-workspace company-directory" aria-labelledby="company-directory-title">
    <div class="jobs-workspace-frame directory-frame">
      <header class="directory-toolbar">
        <div class="jobs-page-heading">
          <h1 id="company-directory-title">公司目录</h1>
          <p>浏览本站有在招职位的公司，了解业务方向和招聘城市。</p>
        </div>
        <form role="search" class="company-search" aria-label="搜索公司" @submit.prevent="search">
          <span class="search-icon" aria-hidden="true"></span>
          <label class="directory-sr" for="company-search">公司名称</label>
          <input id="company-search" v-model="keyword" type="search" maxlength="100" placeholder="搜索公司名称">
          <button type="submit">搜索</button>
        </form>
      </header>

      <div class="directory-controls">
        <div class="directory-summary">
          <h2>{{ searchTerm ? '搜索结果' : '在招公司' }}</h2>
          <span v-if="!loading && !error" class="result-count" role="status">{{ visible.length }} 家公司</span>
          <button v-if="searchTerm && !loading && !error" class="clear-search" type="button" @click="reset">清除搜索</button>
        </div>
        <button class="refresh-list" type="button" :disabled="loading" @click="load">
          <span aria-hidden="true">↻</span>{{ loading ? '正在刷新…' : '刷新列表' }}
        </button>
      </div>

      <div v-if="error" class="jobs-glass-card directory-message" role="alert">
        <h2>公司列表加载失败</h2>
        <p>{{ error }}</p>
        <div class="message-actions">
          <button type="button" @click="load">重新加载</button>
          <RouterLink to="/jobs">前往职位页面</RouterLink>
        </div>
      </div>
      <div v-else-if="loading" class="jobs-glass-card directory-message" role="status">正在读取公司与招聘信息…</div>
      <template v-else>
        <p v-if="requested && !selected" class="company-unavailable" role="status">
          该公司暂时没有可浏览的招聘职位。
          <button type="button" @click="closeCompany">返回公司列表</button>
        </p>
        <div v-if="!visible.length" class="jobs-glass-card directory-message" role="status">
          <h2>{{ searchTerm ? '没有找到该公司' : '暂时没有在招公司' }}</h2>
          <p>{{ searchTerm ? '换个公司名称试试。' : '招聘职位发布后，对应公司会显示在这里。' }}</p>
          <button v-if="searchTerm" type="button" @click="reset">清除搜索</button>
        </div>

        <div v-else class="company-grid" aria-label="公司列表">
          <button v-for="company in visible" :key="company.name" class="jobs-glass-card company-card" type="button"
            :data-company="company.name" :aria-label="`查看${company.name}公司详情，${company.positions.length}个在招职位`"
            aria-haspopup="dialog" @click="openCompany(company.name)">
            <span class="company-card-identity">
              <CompanyLogo :brand="company.profile?.logo" :name="company.name" />
              <span class="company-card-name">
                <strong>{{ company.name }}</strong>
                <span v-if="company.profile" class="company-industry">
                  <span>{{ company.profile.industry }}</span><span>{{ company.profile.listing }}</span>
                </span>
                <span v-else class="company-industry">公司资料待补充</span>
              </span>
            </span>
            <span class="company-card-facts">
              <span class="fact-label">招聘城市</span>
              <span :title="company.cities.join('、')">
                {{ company.cities.slice(0, 3).join('、') || '来源未说明' }}<template v-if="company.cities.length > 3"> 等 {{ company.cities.length }} 城</template>
              </span>
              <span class="fact-label">在招岗位</span>
              <span :title="company.positions[0]?.value.title">{{ company.positions[0]?.value.title }}</span>
            </span>
            <span class="company-card-footer">
              <span><b>{{ company.positions.length }}</b> 个在招职位</span><span aria-hidden="true">→</span>
            </span>
          </button>
        </div>
      </template>
    </div>
    <CompanyDetailsDialog v-if="selected && !loading && !error" :key="selected.name" :company="selected" :tab="tab"
      :return-to="route.fullPath" @close="closeCompany"
      @tab="value => router.replace({ path: '/jobs/recruitment', query: { ...route.query, tab: value === 'jobs' ? 'jobs' : undefined } })" />
  </section>
</template>

<style scoped>
.directory-frame { padding-block: 32px 56px; }
.directory-toolbar, .directory-controls, .directory-summary { display: flex; align-items: center; gap: 16px; }
.directory-toolbar, .directory-controls { justify-content: space-between; }
.directory-toolbar { padding-bottom: 26px; border-bottom: 1px solid var(--detail-line); }
.directory-toolbar .jobs-page-heading { margin: 0; }
.company-search {
  display: flex; align-items: center; gap: 11px; width: min(360px, 40%); padding: 5px 5px 5px 16px;
  background: #ffffffbd; border: 1px solid #b9cee4; border-radius: 13px;
  box-shadow: inset 0 1px 2px #fff, 0 3px 10px #526b8a0b;
}
.company-search:focus-within { border-color: var(--detail-accent); box-shadow: 0 0 0 3px #3677d921; }
.search-icon { flex: none; position: relative; width: 14px; height: 14px; border: 1.7px solid #57708b; border-radius: 50%; }
.search-icon::after { content: ''; position: absolute; right: -4px; bottom: -2px; width: 6px; height: 1.7px; border-radius: 2px; background: #57708b; transform: rotate(45deg); }
.company-search input { min-width: 0; flex: 1; padding: 5px 0; border: 0; background: transparent; color: var(--detail-ink); font: inherit; font-size: 14px; outline: none; }
.company-search input::placeholder { color: #65788f; }
.company-search button { padding: 7px 19px; border: 1px solid #2c60c6; border-radius: 9px; color: #fff; background: linear-gradient(#3879e9, #2456bd); font-size: 14px; font-weight: 600; }
.company-search button:hover { background: #2455b5; }
.directory-controls { min-height: 70px; }
.directory-summary { gap: 10px; }
.directory-summary h2 { margin: 0; font-size: 19px; line-height: 1.5; letter-spacing: -.02em; }
.result-count { padding: 2px 9px; border: 1px solid #c6d9ef; background: #f4f9ff9e; border-radius: 12px; color: #426180; font-size: 12px; }
.refresh-list, .clear-search { display: inline-flex; align-items: center; gap: 5px; padding: 5px 2px; border: 0; background: transparent; color: var(--detail-accent); font-size: 13px; }
.refresh-list span { font: 19px/1 var(--jh-sans); }
.refresh-list:hover:not(:disabled), .clear-search:hover { text-decoration: underline; text-underline-offset: 3px; }
.company-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 18px; align-items: stretch; }
.company-card {
  min-width: 0; display: flex; flex-direction: column; gap: 18px; padding: 24px 22px 16px;
  color: var(--detail-ink); text-align: left; font-family: inherit;
  transition: transform .18s ease, box-shadow .18s ease, border-color .18s;
}
.company-card:hover { transform: translateY(-2px); border-color: #aec8eb; box-shadow: inset 0 1px 1px #fff, 0 9px 24px #426e9c24; }
.company-card-identity { display: flex; align-items: center; gap: 15px; min-width: 0; }
.company-card-name { display: grid; min-width: 0; gap: 4px; }
.company-card-name strong { font-size: 19px; line-height: 1.4; overflow-wrap: anywhere; }
.company-industry { display: flex; flex-wrap: wrap; gap: 0 10px; color: var(--detail-muted); font-size: 13px; line-height: 1.6; }
.company-card :deep(.company-logo) { width: 58px; height: 58px; border-color: #cfdfef; border-radius: 13px; }
.company-card :deep(.brand-mark) { background: #eaf2ff; color: #315e98; }
.company-card :deep(.brand-mark-tme) { background: #f1f6ff; color: #285db6; font-style: italic; }
.company-card-facts { display: grid; grid-template-columns: max-content minmax(0, 1fr); gap: 6px 12px; color: #304b67; font-size: 13px; line-height: 1.65; }
.company-card-facts span { white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.fact-label { color: var(--detail-muted); }
.company-card-footer { display: flex; align-items: center; justify-content: space-between; gap: 12px; width: 100%; margin-top: auto; border-top: 1px solid var(--detail-line); padding-top: 12px; color: var(--detail-accent); font-size: 13px; }
.company-card-footer b { font: 650 16px/1.3 var(--jh-sans); font-variant-numeric: tabular-nums; }
.company-card-footer > span:last-child { font-size: 20px; line-height: 1; }
.directory-message { display: grid; align-content: center; justify-items: center; gap: 12px; min-height: 236px; padding: 30px; text-align: center; font-size: 14px; }
.directory-message h2 { margin: 0; font-size: 20px; }
.directory-message p { margin: 0; color: var(--detail-muted); }
.message-actions { display: flex; align-items: center; gap: 14px; }
.directory-message button, .company-unavailable button { padding: 7px 14px; border: 1px solid #afc7e1; border-radius: 8px; background: #ffffffb8; color: var(--detail-accent); font-size: 13px; }
.directory-message a { color: var(--detail-accent); }
.company-unavailable { margin: 0 0 16px; padding: 12px 16px; border: 1px solid #dfcdac; border-radius: 12px; background: #fff7e8d9; color: #704d1a; font-size: 14px; }
.company-unavailable button { margin-left: 10px; }
.directory-sr { position: absolute; width: 1px; height: 1px; overflow: hidden; clip-path: inset(50%); white-space: nowrap; }
.directory-frame :is(a, button):focus-visible { outline: 2px solid var(--detail-accent); outline-offset: 3px; }
@media (prefers-reduced-motion: reduce) {
  .company-card { transition: none; }
  .company-card:hover { transform: none; }
}
</style>
