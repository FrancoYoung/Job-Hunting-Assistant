<script setup lang="ts">
import { computed } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import type { CurrentUser } from '../api/types'
import { accountProfileEditLink, useAccountProfileOverview } from '../useAccountProfileOverview'
import AccountProfileSections from './AccountProfileSections.vue'
import AvatarSettings from './AvatarSettings.vue'
import PasswordChangeForm from './PasswordChangeForm.vue'

const props = defineProps<{ user: CurrentUser; signingOut: boolean; busy: boolean }>()
defineEmits<{ signOut: [] }>()
const route = useRoute()
const security = computed(() => route.query.tab === 'security')
const profileLocation = computed(() => ({ path: '/account', query: { ...route.query, tab: undefined } }))
const securityLocation = computed(() => ({ path: '/account', query: { ...route.query, tab: 'security' } }))
const { profile, completeness, state, completenessState, retry } = useAccountProfileOverview(() => props.user.userId)
const totalChecks = 5
const completedChecks = computed(() => totalChecks - (completeness.value?.missing.length ?? totalChecks))
</script>

<template>
  <div class="account-toolbar">
    <nav class="account-tabs" aria-label="个人账户栏目">
      <RouterLink :to="profileLocation" :class="{ current: !security }" :aria-current-value="!security ? 'page' : 'false'">个人资料</RouterLink>
      <RouterLink :to="securityLocation" :class="{ current: security }" :aria-current-value="security ? 'page' : 'false'">账号安全</RouterLink>
    </nav>
    <div class="account-tools">
      <RouterLink to="/profile/import">导入简历</RouterLink>
      <RouterLink to="/resumes" class="resume-link">查看我的简历 <span aria-hidden="true">↗</span></RouterLink>
    </div>
  </div>
  <div class="account-columns">
    <div class="account-main-column">
      <template v-if="!security">
        <AvatarSettings :basics-confirmed="profile?.basics.confirmed" :profile-name="profile?.basics.name" :city="profile?.basics.city" :email="profile?.basics.email" :phone="profile?.basics.phone" />
        <AccountProfileSections v-if="profile" :profile="profile" />
        <div v-else-if="state === 'error'" class="account-glass-panel account-panel" role="alert">
          <h2>个人资料暂时无法读取</h2><button class="text-action" type="button" @click="retry">重新读取资料</button>
        </div>
        <p v-else class="account-glass-panel account-panel loading-panel" role="status">正在读取个人资料…</p>
      </template>
      <template v-else>
        <PasswordChangeForm />
        <section class="account-glass-panel account-panel session-panel" aria-labelledby="session-heading">
          <div><h2 id="session-heading">当前会话</h2><p>退出后，可在此浏览器登录其他账号。</p></div>
          <button type="button" class="outline-button" :disabled="busy" @click="$emit('signOut')">{{ signingOut ? '正在退出…' : '退出登录' }}</button>
        </section>
      </template>
    </div>
    <aside class="account-rail" aria-label="账户概览">
      <section v-if="!security" class="account-glass-panel account-panel progress-panel" aria-labelledby="progress-heading">
        <h2 id="progress-heading">资料完整度</h2>
        <template v-if="completeness">
          <div class="progress-caption"><strong>{{ Math.round(completedChecks / totalChecks * 100) }}<small>%</small></strong><span>已完成 {{ completedChecks }} / {{ totalChecks }} 项</span></div>
          <progress :value="completedChecks" :max="totalChecks" aria-label="基础资料完整度"></progress>
          <template v-if="completeness.missing.length">
            <h3>待完善</h3>
            <ul class="pending-list">
              <li v-for="item in completeness.missing" :key="item.field">
                <RouterLink :to="accountProfileEditLink(item.field)">{{ item.message }}<span class="chevron" aria-hidden="true"></span></RouterLink>
              </li>
            </ul>
          </template>
          <p v-else class="ready-note">基础资料已齐备，可前往简历页选用。</p>
        </template>
        <p v-else-if="completenessState === 'error'" role="alert">暂时无法读取完整度。<button class="text-action" type="button" @click="retry">重新读取</button></p>
        <p v-else role="status">正在检查资料…</p>
      </section>
      <section v-else class="account-glass-panel account-panel" aria-labelledby="identity-heading">
        <h2 id="identity-heading">账号信息</h2>
        <dl class="account-facts"><div><dt>用户名</dt><dd>{{ user.username }}</dd></div><div><dt>账号身份</dt><dd>{{ user.role === 'ADMIN' ? '管理员' : '学生' }}</dd></div></dl>
      </section>
      <nav class="account-glass-panel account-panel work-links" aria-labelledby="tools-heading">
        <h2 id="tools-heading">求职工作区</h2>
        <RouterLink to="/applications"><span>投递追踪</span><span class="chevron" aria-hidden="true"></span></RouterLink>
        <RouterLink to="/profile"><span>我的经历</span><span class="chevron" aria-hidden="true"></span></RouterLink>
        <RouterLink to="/jobs"><span>查看岗位匹配</span><span class="chevron" aria-hidden="true"></span></RouterLink>
        <RouterLink v-if="user.role === 'ADMIN'" to="/admin/users"><span>用户管理</span><span class="chevron" aria-hidden="true"></span></RouterLink>
      </nav>
    </aside>
  </div>
</template>

<style scoped>
.account-toolbar { display: flex; justify-content: space-between; align-items: center; gap: 20px; margin-bottom: 15px; }
.account-tabs, .account-tools { display: flex; align-items: center; gap: 9px; }
.account-toolbar a { text-decoration: none; font-size: 14px; line-height: 1.5; }
.account-tabs {
  gap: 3px; padding: 3px; border: 1px solid #ffffffe6; border-radius: 24px;
  background: #f3f8ff91; box-shadow: 0 2px 8px #294f8912, inset 0 0 0 1px #92add522;
  backdrop-filter: blur(12px) saturate(1.1);
}
.account-tabs a { padding: 7px 19px; color: #3d5570; border-radius: 20px; font-weight: 600; }
.account-tabs a:hover { background: #fff9; }
.account-tabs a.current { color: #fff; background: linear-gradient(125deg, #396dce, var(--account-accent)); box-shadow: inset 0 1px 1px #ffffff36, 0 2px 5px #2b59a829; }
.account-tools a, .outline-button {
  padding: 7px 15px; border: 1px solid #a6bdd480; border-radius: 18px;
  background: #ffffffa8; color: #344d68; box-shadow: inset 0 1px 0 #ffffffe6;
  font: 550 13px/1.5 var(--jh-sans);
}
.account-tools a:hover, .outline-button:hover:not(:disabled) { background: #f4faff; border-color: #8eacce; color: var(--account-accent); }
.account-tools .resume-link { color: var(--account-accent); border-color: #85a9d299; background: #eef6ffc7; }
.account-toolbar a:focus-visible, .account-panel :is(a, button):focus-visible { outline: 2px solid var(--account-accent); outline-offset: 3px; }
.resume-link span { margin-left: 4px; }
.account-columns { display: grid; grid-template-columns: minmax(0, 2.12fr) minmax(260px, 1fr); gap: 18px; align-items: start; }
@media (max-width: 900px) {
  .account-toolbar { flex-wrap: wrap; }
  .account-columns { grid-template-columns: minmax(0, 1fr); }
}
.account-main-column, .account-rail { display: grid; min-width: 0; gap: 14px; }
.account-panel { min-width: 0; padding: 23px var(--account-card-padding); }
.account-panel h2 { margin: 0; font-size: 18px; line-height: 1.5; letter-spacing: -.02em; }
.account-panel p { margin: 10px 0 0; color: var(--account-muted, #506579); font-size: 14px; line-height: 1.65; }
.account-panel.loading-panel { margin: 0; font-size: 14px; color: var(--account-muted, #506579); }
.progress-caption { display: flex; align-items: baseline; justify-content: space-between; gap: 10px; margin: 14px 0 7px; font-variant-numeric: tabular-nums; }
.progress-caption strong { color: var(--account-accent); font-size: 34px; font-weight: 650; line-height: 1.15; letter-spacing: -.05em; }
.progress-caption small { font-size: 16px; margin-left: 2px; }
.progress-caption span { color: var(--account-muted, #506579); font-size: 12px; }
.progress-panel progress {
  --track: #d6e4f4; --fill: linear-gradient(90deg, #64a0ec, var(--account-accent));
  display: block; width: 100%; height: 7px; border: 0; border-radius: 6px; overflow: hidden;
  appearance: none; background: var(--track); color: var(--account-accent);
}
.progress-panel progress::-webkit-progress-bar { border-radius: 6px; background: var(--track); }
.progress-panel progress::-webkit-progress-value { border-radius: 6px; background: var(--fill); }
.progress-panel progress::-moz-progress-bar { border-radius: 6px; background: var(--fill); }
.progress-panel h3 { margin: 20px 0 4px; padding-top: 16px; border-top: 1px solid var(--account-line, #cedfec); font-size: 14px; }
.pending-list { margin: 0; padding: 0; list-style: none; }
.pending-list a, .work-links a { display: flex; justify-content: space-between; align-items: center; gap: 18px; color: #344d68; text-decoration: none; font-size: 14px; }
.pending-list a { padding: 7px 0; font-size: 13px; }
.chevron { flex-shrink: 0; width: 7px; height: 7px; margin-right: 2px; border: solid #6985a4; border-width: 1.5px 1.5px 0 0; transform: rotate(45deg); }
.work-links { padding-bottom: 10px; }
.work-links h2 { margin-bottom: 8px; }
.work-links a { min-height: 42px; border-top: 1px solid var(--account-line, #cedfec); }
.work-links h2 + a { border-top: 0; }
.pending-list a:hover, .work-links a:hover { color: var(--account-accent); text-decoration: underline; text-underline-offset: 3px; }
.text-action { padding: 5px 0; border: 0; background: transparent; color: var(--account-accent); font: 500 14px/1.5 var(--jh-sans); }
.session-panel { display: flex; align-items: center; justify-content: space-between; gap: 16px; }
.session-panel p { margin-top: 6px; }
.account-facts { margin: 12px 0 0; font-size: 14px; }
.account-facts div { display: flex; align-items: baseline; justify-content: space-between; gap: 18px; padding: 7px 0; }
.account-facts dt { flex-shrink: 0; color: var(--account-muted, #506579); }
.account-facts dd { margin: 0; overflow-wrap: anywhere; }
</style>
