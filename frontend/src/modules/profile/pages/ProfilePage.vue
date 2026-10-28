<script setup lang="ts">
import { ref, nextTick } from 'vue'
import { RouterLink } from 'vue-router'
import ProfileLayout from '../components/ProfileLayout.vue'
import DraftActions from '../components/DraftActions.vue'
import GuestSync from '../components/GuestSync.vue'
import ServerGuestDraft from '../components/ServerGuestDraft.vue'
import { useProfileDraft } from '../composables/useProfileDraft'
import { moduleLabels, newExperience } from '../domain/profile'
import type { ExperienceModule } from '../api/types'
const { state, completeness, touch } = useProfileDraft()
const module = ref<ExperienceModule>('PROJECT')
const removing = ref<string | null>(null)
const serverDraftBusy = ref(false)
function editBasic() { state.document.basics.confirmed = false; touch() }
async function add() {
  if (state.document.experiences.length >= 200) { state.error = '最多保存 200 条经历。'; return }
  const entry = newExperience(module.value); state.document.experiences.push(entry); touch()
  await nextTick(); document.getElementById(`entry-${entry.factId}`)?.scrollIntoView({ behavior: 'smooth', block: 'center' })
  document.getElementById(`title-${entry.factId}`)?.focus()
}
function remove(id: string) { state.document.experiences = state.document.experiences.filter(e => e.factId !== id); removing.value = null; touch() }
function locate(field: string) {
  const target = ['contact', 'basics'].includes(field) ? 'basics' : 'experiences'
  document.getElementById(target)?.scrollIntoView({ behavior: 'smooth', block: 'start' })
  document.getElementById(target)?.querySelector<HTMLElement>('input,select,button')?.focus()
}
</script>
<template>
  <ProfileLayout title="个人经历库" description="把真实经历整理成可核对的事实。没有实习经历，也可以从课程项目开始。" :pending-content="serverDraftBusy">
    <p class="note">有现成简历？<RouterLink to="/profile/import">导入文字并核对</RouterLink>。也可以直接填写下方表单。修改已确认内容后，需要重新确认。</p>
    <section class="card" aria-labelledby="check-title">
      <h2 id="check-title">资料完整性 <span class="small">{{ completeness.complete ? '必填类别已齐全' : `还需补充 ${completeness.missing.length} 项` }}</span></h2>
      <p v-if="completeness.complete" class="success">已确认基本信息、联系方式、教育、求职方向和展示经历。</p>
      <ul v-else><li v-for="item in completeness.missing" :key="item.field">
        <RouterLink v-if="item.field === 'preferences'" to="/profile/preferences">{{ item.message }}</RouterLink>
        <button v-else type="button" class="locate-button" @click="locate(item.field)">{{ item.message }}</button>
      </li></ul>
    </section>
    <form id="basics" class="card" @submit.prevent>
      <h2>基本信息与联系方式</h2>
      <div class="grid">
        <label>姓名<input v-model="state.document.basics.name" autocomplete="name" maxlength="100" @input="editBasic"></label>
        <label>所在城市（选填）<input v-model="state.document.basics.city" maxlength="100" @input="editBasic"></label>
        <label>联系电话<input v-model="state.document.basics.phone" type="tel" autocomplete="tel" maxlength="100" @input="editBasic"></label>
        <label>邮箱<input v-model="state.document.basics.email" type="email" autocomplete="email" maxlength="200" @input="editBasic"></label>
      </div>
      <label class="check"><input v-model="state.document.basics.confirmed" type="checkbox" @change="touch">我已核对基本信息与联系方式</label>
    </form>
    <section id="experiences" class="card" aria-labelledby="experience-title">
      <h2 id="experience-title">经历条目 <span class="small">{{ state.document.experiences.length }} / 200</span></h2>
      <p class="small">教育、技能、课程项目、实习和自定义模块均可独立管理。原文未提供的内容留空。</p>
      <div class="add-row"><label>新增类别<select v-model="module"><option v-for="(label, key) in moduleLabels" :key="key" :value="key">{{ label }}</option></select></label><button type="button" class="primary-button" @click="add">新增经历</button></div>
      <p v-if="!state.document.experiences.length" class="note">还没有经历。先添加教育经历，再记录一项课程项目即可。</p>
    </section>
    <article v-for="(entry, index) in state.document.experiences" :id="`entry-${entry.factId}`" :key="entry.factId" class="card">
      <div class="entry-heading"><h2>{{ index + 1 }}. {{ moduleLabels[entry.module] }}</h2><span class="small">{{ entry.confirmed ? '已确认' : '待核对' }}</span></div>
      <div class="grid" @input="entry.confirmed = false; touch()">
        <label>模块类别<select v-model="entry.module" @change="entry.confirmed = false; touch()"><option v-for="(label, key) in moduleLabels" :key="key" :value="key">{{ label }}</option></select></label>
        <label v-if="entry.module === 'CUSTOM'">自定义模块名称<input v-model="entry.customModule" maxlength="100"></label>
        <label>标题（必填）<input :id="`title-${entry.factId}`" v-model="entry.title" maxlength="200" :placeholder="entry.module === 'EDUCATION' ? '例如：软件工程本科' : '填写真实的项目或经历名称'"></label>
        <label>学校 / 组织（选填）<input v-model="entry.organization" maxlength="200"></label>
        <label>开始时间（选填）<input v-model="entry.startDate" type="month"></label>
        <label>结束时间（选填，进行中留空）<input v-model="entry.endDate" type="month"></label>
        <label v-if="entry.module === 'SKILL'">掌握状态<select v-model="entry.mastery" @change="entry.confirmed = false; touch()"><option value="UNSPECIFIED">未提供证据 / 尚未说明</option><option value="MASTERED">确认掌握</option><option value="NOT_MASTERED">明确不会</option></select></label>
        <label class="full">事实描述<textarea v-model="entry.originalText" rows="5" maxlength="10000" placeholder="记录你实际做过的工作、学习和成果。缺失信息可以留空。"></textarea></label>
      </div>
      <details v-if="entry.source.origin !== 'MANUAL'"><summary>查看{{ entry.source.origin === 'PDF_IMPORT' ? 'PDF 提取' : '文字导入' }}原文</summary><pre>{{ entry.source.excerpt }}</pre></details>
      <p v-else class="small">来源：手工填写</p>
      <label class="check"><input v-model="entry.confirmed" type="checkbox" @change="touch">我已核对，确认以上内容为真实经历</label>
      <div class="actions"><button type="button" class="danger-button" @click="removing = entry.factId">删除此条</button></div>
      <div v-if="removing === entry.factId" class="note" role="alert">确认删除“{{ entry.title || '未命名经历' }}”？<div class="actions"><button class="danger-button" @click="remove(entry.factId)">确认删除</button><button class="secondary-button" @click="removing = null">取消</button></div></div>
    </article>
    <DraftActions /><ServerGuestDraft @busy="serverDraftBusy = $event" /><GuestSync />
  </ProfileLayout>
</template>
<style scoped>
.locate-button { background: none; border: 0; padding: 6px 0; color: #126c65; text-decoration: underline; text-align: left; }
.entry-heading { display: flex; align-items: baseline; justify-content: space-between; gap: 12px; }
.add-row { display: flex; align-items: flex-end; gap: 12px; flex-wrap: wrap; }
.add-row label { min-width: 220px; flex: 1; }
li { margin: 6px 0; }
</style>
