<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { useAccountSession } from '@/modules/account'
import { getTargetDetails, type JobTargetDetails } from '@/modules/jobs'
import ProfileLayout from '../components/ProfileLayout.vue'
import DraftActions from '../components/DraftActions.vue'
import ServerGuestDraft from '../components/ServerGuestDraft.vue'
import LibraryTools from '../components/LibraryTools.vue'
import { isSupplement as isQaSupplement, orderEntries, type SortOrder } from '../domain/library-tools'
import ExperienceHistory from '../components/ExperienceHistory.vue'
import ExperienceInsights from '../components/ExperienceInsights.vue'
import ExperienceEditor from '../components/ExperienceEditor.vue'
import { useProfileDraft } from '../composables/useProfileDraft'
import { useProfileSync } from '../composables/useProfileSync'
import { moduleLabels, newExperience } from '../domain/profile'
import {
  filterExperiences,
  usableExperience,
  type LibraryFilter,
  type ReviewFilter,
} from '../domain/library'
import type { Experience, ExperienceModule } from '../api/types'
const { state, completeness, touch } = useProfileDraft(),
  account = useAccountSession()
const sync = useProfileSync()
const route = useRoute(),
  target = ref<JobTargetDetails | null>(null),
  targetError = ref('')
let targetRequest = 0
const resumeLocation = computed(() => ({
  path: '/resumes',
  query: { new: '1', ...(target.value ? { targetId: target.value.target.targetId } : {}) },
}))
const importLocation = computed(() => ({
  path: '/profile/import',
  query: typeof route.query.targetId === 'string' ? { targetId: route.query.targetId } : {},
}))
watch(
  () => [route.query.targetId, account.epoch.value],
  async () => {
    const run = ++targetRequest
    target.value = null
    targetError.value = ''
    if (typeof route.query.targetId !== 'string') return
    try {
      const value = await getTargetDetails(route.query.targetId)
      if (run === targetRequest) target.value = value
    } catch {
      if (run === targetRequest) targetError.value = '此前选择的目标暂不可用，请重新选择岗位。'
    }
  },
  { immediate: true },
)
onBeforeUnmount(() => {
  targetRequest++
})
const category = ref<LibraryFilter>('ALL'),
  review = ref<ReviewFilter>('ALL'),
  query = ref('')
const editing = ref<Experience | null>(null),
  isNew = ref(false),
  removing = ref<Experience | null>(null)
const editor = ref<InstanceType<typeof ExperienceEditor> | null>(null)
const editorTrigger = ref<HTMLElement | null>(null),
  serverDraftBusy = ref(false),
  expandedId = ref<string | null>(null)
const basicOpen = ref(false),
  removed = ref<Experience | null>(null)
const draftActions = ref<InstanceType<typeof DraftActions> | null>(null)
function readAccount() {
  saveLocation()
  void draftActions.value?.readAccount()
}
const order = ref<SortOrder>('original')
const mainExperiences = computed(() => state.document.experiences.filter((e) => !isQaSupplement(e)))
const qaSupplements = computed(() => state.document.experiences.filter(isQaSupplement))
const ready = computed(() => mainExperiences.value.filter(usableExperience).length)
const pending = computed(() => mainExperiences.value.filter((e) => !e.confirmed).length)
const archiveHeading = ref<HTMLElement | null>(null)
const overview = computed(
  () =>
    [
      { filter: 'ALL', label: '全部经历', count: mainExperiences.value.length },
      { filter: 'READY', label: '可用于简历', count: ready.value },
      { filter: 'PENDING', label: '待核对', count: pending.value },
    ] as const,
)
const visible = computed(() =>
  orderEntries(
    filterExperiences(mainExperiences.value, query.value, category.value, review.value),
    order.value,
  ),
)
const categories = computed(() =>
  Object.entries(moduleLabels).map(([key, label]) => ({
    key: key as ExperienceModule,
    label,
    count: mainExperiences.value.filter((e) => e.module === key).length,
  })),
)
const completedFields = computed(() => 5 - completeness.value.missing.length)
const preferred = [
  'EDUCATION',
  'PROJECT',
  'INTERNSHIP',
  'SKILL',
  'CAMPUS',
  'COMPETITION',
] as ExperienceModule[]
function editBasic() {
  touch()
}
function confirmAllPending() {
  let changed = false
  for (const entry of mainExperiences.value) {
    if (!entry.confirmed && entry.originalText.trim()) {
      entry.confirmed = true
      changed = true
    }
  }
  if (changed) {
    touch()
    void sync.save()
  }
}
function open(entry: Experience, creating = false) {
  editorTrigger.value = document.activeElement as HTMLElement
  isNew.value = creating
  editing.value = JSON.parse(JSON.stringify(entry))
}
function add(module: ExperienceModule = 'PROJECT') {
  if (state.document.experiences.length >= 200) {
    state.error = '最多保存 200 条经历。'
    return
  }
  open(newExperience(module), true)
}
function closeEditor() {
  editing.value = null
  void nextTick(() => editorTrigger.value?.focus())
}
function complete(entry: Experience) {
  const index = state.document.experiences.findIndex((e) => e.factId === entry.factId)
  if (index < 0) state.document.experiences.push(entry)
  else state.document.experiences[index] = entry
  touch()
  expandedId.value = entry.factId
  closeEditor()
  void sync.save()
}
function restoreRemoved() {
  if (!removed.value || state.busy || state.document.experiences.length >= 200) return
  if (!state.document.experiences.some((e) => e.factId === removed.value!.factId))
    state.document.experiences.push(removed.value)
  removed.value = null
  touch()
  void sync.save()
}
watch(account.epoch, () => {
  removed.value = null
  editing.value = null
  removing.value = null
  expandedId.value = null
})
function remove() {
  if (!removing.value) return
  removed.value = JSON.parse(JSON.stringify(removing.value))
  state.document.experiences = state.document.experiences.filter((e) => e.factId !== removing.value!.factId)
  removing.value = null
  touch()
  void sync.save()
}
function toggle(id: string) {
  expandedId.value = expandedId.value === id ? null : id
  removing.value = null
}
function reviewLabel(entry: Experience) {
  if (!entry.confirmed) return '待核对'
  if (usableExperience(entry)) return '可用于简历'
  if (entry.originalText.length > 6000) return '已确认 · 描述需精简'
  if (entry.module === 'SKILL' && entry.mastery === 'NOT_MASTERED') return '明确不会 · 不用于简历'
  return '已确认 · 待补描述'
}
function detailId(entry: Experience) {
  return `experience-${encodeURIComponent(entry.factId)}`
}
function restoreHistory(entries: Experience[]) {
  state.document.experiences = entries
  removed.value = null
  removing.value = null
  expandedId.value = null
  touch()
  resetFilters()
  void sync.save()
}
function appendBackup(rows: Experience[]) {
  if (state.busy || sync.busy.value || state.document.experiences.length + rows.length > 200) return
  state.document.experiences.push(...rows)
  touch()
  showArchive('PENDING')
  void sync.save()
}
function removeWithConfirmation(entry: Experience) {
  if (state.busy || !window.confirm('确认删除“' + entry.title + '”？其他经历会保留。')) return
  removing.value = entry
  remove()
}
function resetFilters() {
  query.value = ''
  category.value = 'ALL'
  review.value = 'ALL'
}
function showArchive(filter: ReviewFilter) {
  resetFilters()
  review.value = filter
  archiveHeading.value?.focus({ preventScroll: true })
  archiveHeading.value?.scrollIntoView({ block: 'start' })
}
function locate(field: string) {
  if (field === 'basics' || field === 'contact') {
    basicOpen.value = true
    void nextTick(() =>
      document.getElementById(field === 'contact' ? 'profile-phone' : 'profile-name')?.focus(),
    )
  } else add(field === 'education' ? 'EDUCATION' : 'PROJECT')
}
function saveLocation() {
  document.getElementById('profile-sync')?.scrollIntoView({ behavior: 'smooth', block: 'center' })
  document.getElementById('profile-sync')?.querySelector('button')?.focus({ preventScroll: true })
}
// The account dossier links directly to a saved section, or to its empty editor.
onMounted(() => {
  let handled: string | null = null
  watch(
    [() => route.query.section, sync.ready, account.epoch],
    ([section, ready, epoch]) => {
      if (typeof section !== 'string' || !account.isAuthenticated.value) {
        handled = null
        return
      }
      if (!ready || handled === `${epoch}/${section}`) return
      handled = `${epoch}/${section}`
      if (section === 'basics' || section === 'contact') {
        locate(section)
        return
      }
      if (!Object.hasOwn(moduleLabels, section) || editing.value) return
      const module = section as ExperienceModule
      const entries = state.document.experiences.filter((entry) => entry.module === module)
      if (!entries.length) {
        add(module)
        return
      }
      showArchive('ALL')
      category.value = module
      expandedId.value = entries[0].factId
      if (entries.length === 1) open(entries[0])
    },
    { immediate: true, flush: 'post' },
  )
})
</script>
<template>
  <ProfileLayout
    title="我的经历"
    description="把教育、实习和项目经历整理在一起，写简历时随时选用。"
    :pending-content="serverDraftBusy || editor?.modified === true"
  >
    <template #actions>
      <button type="button" class="primary-button" :disabled="state.busy" @click="add()">
        <span aria-hidden="true">＋</span> 添加经历
      </button>
      <RouterLink class="secondary-button" :to="importLocation"
        >导入简历 <span aria-hidden="true">↗</span></RouterLink
      >
    </template>
    <template #overview>
      <section class="experience-overview" aria-labelledby="overview-title">
        <h2 id="overview-title">经历概览</h2>
        <div class="overview-metrics">
          <button
            v-for="item in overview"
            :key="item.filter"
            type="button"
            aria-controls="experience-archive"
            :disabled="sync.loading.value || !state.document.experiences.length"
            :aria-label="`查看${item.label}，${item.count}条`"
            @click="showArchive(item.filter)"
          >
            <strong>{{ sync.loading.value ? '…' : item.count }}</strong
            ><span>{{ item.label }}</span>
          </button>
        </div>
      </section>
    </template>
    <p v-if="removed" class="undo-notice" role="status">
      已删除“{{ removed.title }}”
      <button type="button" class="text-button" :disabled="state.busy" @click="restoreRemoved">
        撤销删除
      </button>
    </p>
    <div class="library-layout">
      <div class="library-main">
        <section id="experience-archive" class="library-panel" aria-labelledby="library-title">
          <div class="panel-heading">
            <h2 id="library-title" ref="archiveHeading" tabindex="-1">经历档案</h2>
            <div class="heading-tools">
              <button
                v-if="pending > 0"
                type="button"
                class="text-button"
                :disabled="state.busy"
                @click="confirmAllPending"
              >
                一键确认全部待核对（{{ pending }}）
              </button>
              <span class="draft-status" v-if="!account.isAuthenticated.value">本机草稿</span>
            </div>
          </div>
          <LibraryTools
            v-if="sync.ready.value"
            :key="account.epoch.value"
            v-model:order="order"
            :entries="state.document.experiences"
            :visible="visible"
            :busy="
              state.busy ||
              sync.busy.value ||
              !!sync.preview.value ||
              !!sync.reader.preview.value ||
              state.externalChanged
            "
            @append="appendBackup"
            @edit="open"
            @remove="removeWithConfirmation"
          />
          <template v-if="mainExperiences.length">
            <div class="filter-row">
              <label class="search"
                ><span class="sr-only">搜索经历</span><span class="search-icon" aria-hidden="true"></span
                ><input v-model="query" type="search" placeholder="搜索经历、学校或公司"
              /></label>
              <label
                ><span class="sr-only">按核对状态筛选</span
                ><select v-model="review">
                  <option value="ALL">全部状态</option>
                  <option value="PENDING">待核对</option>
                  <option value="READY">可用于简历</option>
                </select></label
              >
            </div>
            <div class="category-tabs" role="group" aria-label="按经历类别筛选">
              <button type="button" :aria-pressed="category === 'ALL'" @click="category = 'ALL'">
                全部 <span>{{ mainExperiences.length }}</span>
              </button>
              <button
                v-for="item in categories.filter((c) => c.count || preferred.includes(c.key))"
                :key="item.key"
                type="button"
                :aria-pressed="category === item.key"
                @click="category = item.key"
              >
                {{ item.label }} <span v-if="item.count">{{ item.count }}</span>
              </button>
            </div>
          </template>
          <div v-if="!mainExperiences.length" class="library-empty">
            <div class="empty-copy">
              <h3>从一段教育经历开始</h3>
              <p>记下学校、专业和就读时间，再补充项目、实习或校园活动。</p>
              <div class="empty-actions">
                <button type="button" class="empty-action" :disabled="state.busy" @click="add('EDUCATION')">
                  添加教育经历 <span aria-hidden="true">→</span>
                </button>
                <button
                  v-if="account.isAuthenticated.value"
                  type="button"
                  class="text-button empty-account-read"
                  @click="readAccount"
                >
                  读取账号中的经历
                </button>
              </div>
            </div>
            <div class="notebook-scene" aria-hidden="true">
              <div class="index-book">
                <i class="book-tab"></i><i class="book-tab second"></i><i class="book-tab third"></i
                ><i class="book-front"></i><i class="book-binding"></i><span class="book-label"></span>
              </div>
            </div>
          </div>
          <div v-else-if="!visible.length" class="no-results">
            <h3>没有找到对应经历</h3>
            <p>可以更换关键词，或清除筛选条件。</p>
            <button type="button" class="secondary-button" @click="resetFilters">清除筛选</button>
          </div>
          <div v-else class="experience-list">
            <div class="list-labels" aria-hidden="true">
              <span>类别</span><span>经历 / 学校或组织</span><span>核对状态</span><span></span>
            </div>
            <article
              v-for="entry in visible"
              :key="entry.factId"
              class="experience-card"
              :class="{ open: expandedId === entry.factId }"
            >
              <h3 class="entry-heading">
                <button
                  type="button"
                  class="entry-toggle"
                  :aria-expanded="expandedId === entry.factId"
                  :aria-controls="detailId(entry)"
                  @click="toggle(entry.factId)"
                >
                  <span class="category-label">{{
                    entry.module === 'CUSTOM' ? entry.customModule : moduleLabels[entry.module]
                  }}</span>
                  <span class="entry-title"
                    ><strong>{{ entry.title }}</strong
                    ><small>{{ entry.organization || '未填写学校或组织' }}</small></span
                  >
                  <span
                    class="review-label"
                    :class="{ ready: usableExperience(entry), pending: !entry.confirmed }"
                    >{{ reviewLabel(entry) }}</span
                  >
                  <span class="entry-chevron" aria-hidden="true"></span>
                </button>
              </h3>
              <div
                :id="detailId(entry)"
                class="entry-reveal"
                :inert="expandedId !== entry.factId"
                :aria-hidden="expandedId !== entry.factId"
              >
                <div>
                  <div class="entry-content">
                    <p v-if="entry.startDate || entry.endDate" class="entry-meta">
                      {{ entry.startDate || '未填起始时间' }} — {{ entry.endDate || '至今' }}
                    </p>
                    <p class="entry-description">
                      {{ entry.originalText || '还没有描述，点击编辑补充你做过的事。' }}
                    </p>
                    <div class="entry-bottom">
                      <span>{{
                        entry.source.origin === 'MANUAL'
                          ? '手动记录'
                          : entry.source.origin === 'PDF_IMPORT'
                            ? '从 PDF 导入'
                            : '从文字导入'
                      }}</span>
                      <div>
                        <button
                          type="button"
                          class="text-button"
                          :aria-label="`编辑${entry.title}`"
                          :disabled="state.busy"
                          @click="open(entry)"
                        >
                          {{ entry.confirmed ? '编辑' : '核对与编辑' }}</button
                        ><button
                          type="button"
                          class="delete-button"
                          :aria-label="`删除${entry.title}`"
                          :disabled="state.busy"
                          @click="removing = entry"
                        >
                          删除
                        </button>
                      </div>
                    </div>
                    <div v-if="removing?.factId === entry.factId" class="delete-confirm" role="alert">
                      <p>确认删除“{{ entry.title }}”？确认后自动保存到经历库。</p>
                      <button type="button" class="secondary-button" @click="removing = null">取消</button>
                      <button type="button" class="danger-button" @click="remove">确认删除</button>
                    </div>
                  </div>
                </div>
              </div>
            </article>
          </div>
          <div v-if="mainExperiences.length" class="add-types">
            <span>快速添加</span
            ><button
              v-for="key in preferred"
              :key="key"
              type="button"
              class="text-button"
              :disabled="state.busy"
              @click="add(key)"
            >
              {{ moduleLabels[key] }}</button
            ><button type="button" class="text-button" :disabled="state.busy" @click="add('CUSTOM')">
              {{ moduleLabels.CUSTOM }}
            </button>
          </div>
        </section>
        <details v-if="qaSupplements.length" class="basics-panel qa-supplements-panel">
          <summary>
            <span
              >AI 对话补充事实<small>来自历史 AI 问答，仅作为事实核对依据，不默认塞入简历正文</small></span
            ><span class="summary-status"
              >{{ qaSupplements.length }} 条 <b class="summary-chevron" aria-hidden="true"></b
            ></span>
          </summary>
          <div class="qa-list">
            <article v-for="entry in qaSupplements" :key="entry.factId" class="qa-item">
              <div>
                <strong>{{ entry.title.replace(/^问答补充：/, '') }}</strong>
                <p>{{ entry.originalText }}</p>
              </div>
              <div class="qa-actions">
                <button type="button" class="text-button" :disabled="state.busy" @click="open(entry)">
                  编辑</button
                ><button
                  type="button"
                  class="delete-button"
                  :disabled="state.busy"
                  @click="removeWithConfirmation(entry)"
                >
                  删除
                </button>
              </div>
            </article>
          </div>
        </details>
        <details
          id="basics"
          class="basics-panel"
          :open="basicOpen"
          @toggle="basicOpen = ($event.target as HTMLDetailsElement).open"
        >
          <summary>
            <span
              >基本信息与联系方式<small>{{ state.document.basics.name || '用于简历页眉' }}</small></span
            ><span class="summary-status"
              >{{ state.document.basics.confirmed ? '已核对' : '去完善' }}
              <b class="summary-chevron" aria-hidden="true"></b
            ></span>
          </summary>
          <form @submit.prevent="void sync.save()">
            <p class="small">至少填写姓名和一种联系方式，核对后可用于生成简历。</p>
            <div class="grid">
              <label
                >姓名<input
                  id="profile-name"
                  v-model="state.document.basics.name"
                  autocomplete="name"
                  maxlength="100"
                  @input="editBasic" /></label
              ><label
                >所在城市 · 选填<input
                  v-model="state.document.basics.city"
                  maxlength="100"
                  @input="editBasic" /></label
              ><label
                >联系电话<input
                  id="profile-phone"
                  v-model="state.document.basics.phone"
                  type="tel"
                  autocomplete="tel"
                  maxlength="100"
                  @input="editBasic" /></label
              ><label
                >邮箱<input
                  v-model="state.document.basics.email"
                  type="email"
                  autocomplete="email"
                  maxlength="200"
                  @input="editBasic"
              /></label>
            </div>
            <div class="actions">
              <label class="check" style="margin: 0"
                ><input
                  v-model="state.document.basics.confirmed"
                  type="checkbox"
                  @change="touch"
                />我已核对基本信息与联系方式</label
              ><button type="submit" class="secondary-button" :disabled="state.busy">立即保存</button>
            </div>
          </form>
        </details>
        <div id="profile-save"><DraftActions ref="draftActions" /></div>
        <details v-if="!account.isAuthenticated.value" class="advanced">
          <summary>登录前的资料接续</summary>
          <ServerGuestDraft @busy="serverDraftBusy = $event" />
        </details>
      </div>
      <aside class="library-aside">
        <section class="progress-panel">
          <h2>资料准备度</h2>
          <div class="ready-count">
            <strong>{{ completedFields }}<small> / 5</small></strong
            ><span>项基础资料已完成</span>
          </div>
          <progress :value="completedFields" max="5" aria-label="资料准备度"></progress>
          <ul class="checklist">
            <li v-for="item in completeness.missing" :key="item.field">
              <RouterLink
                v-if="item.field === 'preferences'"
                :to="{ path: '/profile/preferences', query: importLocation.query }"
                >{{ item.message }} <span aria-hidden="true">→</span></RouterLink
              >
              <button v-else type="button" @click="locate(item.field)">
                {{ item.message }} <span aria-hidden="true">→</span>
              </button>
            </li>
            <li v-if="completeness.complete" class="complete">✓ 基础资料已准备好</li>
          </ul>
        </section>
        <section class="next-panel">
          <h2>使用这些经历</h2>
          <p v-if="target" class="target-context">
            <small>已选择目标岗位</small><strong>{{ target.company }} · {{ target.target.title }}</strong>
          </p>
          <p v-if="targetError" class="small" role="alert">{{ targetError }}</p>
          <RouterLink :to="resumeLocation" class="next-link"
            ><span><strong>创建简历</strong><small>选取已确认经历，组合成稿</small></span
            ><b aria-hidden="true">↗</b></RouterLink
          >
          <RouterLink to="/jobs" class="next-link"
            ><span>按经历匹配岗位</span><b aria-hidden="true">↗</b></RouterLink
          >
          <RouterLink to="/jobs/jd" class="next-link"
            ><span>分析已有岗位描述</span><b aria-hidden="true">↗</b></RouterLink
          >
          <RouterLink to="/ai-tools/photo" class="next-link"
            ><span>制作简历证件照</span><b aria-hidden="true">↗</b></RouterLink
          >
          <p v-if="!account.isAuthenticated.value" class="small">生成简历和 AI 优化需要登录。</p>
        </section>
        <ExperienceHistory
          v-if="account.isAuthenticated.value && sync.ready.value && sync.synced.value && !sync.busy.value"
          :key="account.epoch.value"
          :entries="state.document.experiences"
          @restore="restoreHistory"
        />
        <ExperienceInsights
          v-if="!sync.loading.value"
          :entries="state.document.experiences"
          :busy="state.busy"
          @edit="open"
        />
      </aside>
    </div>
    <ExperienceEditor
      v-if="editing"
      :key="editing.factId"
      ref="editor"
      :entry="editing"
      :is-new="isNew"
      @complete="complete"
      @close="closeEditor"
    />
  </ProfileLayout>
</template>
<style scoped src="../library.css"></style>
<style scoped src="../experience-content.css"></style>
