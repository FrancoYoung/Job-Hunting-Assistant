<script setup lang="ts">
import { computed, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { useContinuation } from '../continuation'
import { useAccountSession } from '../session'
import { intentStateLabels, targetStateLabels, transferStateLabels } from '../workflowLabels'

const route = useRoute()
const session = useAccountSession()
const state = useContinuation()
const { intent, transfer, capabilities, busy, error, canClaim, canInspect, canApply, canRetry, canContinueTarget, readyLocation } = state
const hasIntent = computed(() => route.query.intentId !== undefined)
watch([() => route.query.intentId, session.epoch, session.isAuthenticated], ([intentId, , authenticated]) => {
  if (authenticated) void state.load(intentId)
}, { immediate: true })
</script>

<template>
  <section>
    <span class="eyebrow">登录后接续</span><h1>核对资料与目标岗位</h1>
    <p class="muted">当前账号：{{ session.user.value?.username }}。登录已成功，资料接续和岗位校验分别处理。</p>
    <div class="module-card">
      <div class="card-heading"><h2>接续状态</h2><button class="secondary-button" type="button" :disabled="Boolean(busy)" @click="state.load(route.query.intentId)">{{ busy === 'LOAD' ? '查询中…' : '刷新状态' }}</button></div>
      <p v-if="busy" role="status" aria-live="polite">正在处理，请稍候…</p>
      <p v-if="error" class="error-message" role="alert">{{ error }}</p>
      <template v-if="!hasIntent && !busy">
        <h3>当前没有接续入口</h3><p>此页面只查看已有任务，不会自行创建或迁移资料。请从目标岗位的生成入口发起接续。</p>
        <p class="muted">简历模块需要接入 A 的公开接续能力，当前入口尚未完成联调。</p>
        <ul v-if="capabilities" class="dependency-list"><li>经历资料服务：{{ capabilities.profileReady ? '已接入' : '等待模块 B 接入' }}</li><li>岗位目标服务：{{ capabilities.targetReady ? '已接入' : '等待模块 C 接入' }}</li></ul>
      </template>
      <template v-if="intent">
        <p class="status-line">{{ intentStateLabels[intent.intentState] }}</p>
        <p>目标岗位：<strong>{{ intent.targetDisplayName || '待岗位服务确认' }}</strong></p>
        <button v-if="canClaim" class="primary-button" type="button" :disabled="Boolean(busy)" @click="state.claim()">核对并认领到当前账号</button>
        <p v-if="canClaim" class="muted">认领后，原游客空间将绑定当前账号；不会自动覆盖已有经历。</p>
        <p v-if="intent.intentState === 'EXPIRED'" class="warning-message">请重新选择接续入口。这个页面不会删除原资料。</p>
      </template>
    </div>

    <div v-if="transfer" class="module-card">
      <h2>经历资料接续</h2><p class="status-line">{{ transferStateLabels[transfer.transferState] }}</p>
      <p v-if="transfer.errorCode" class="warning-message">处理原因：{{ transfer.errorCode }}</p>
      <div v-if="transfer.inspectionState === 'CONFLICT'" class="warning-message">
        <h3>已有资料需要你核对</h3>
        <p v-if="transfer.conflictSummary">涉及 {{ transfer.conflictSummary.itemCount }} 项，范围：{{ transfer.conflictSummary.affectedSections.join('、') || '由经历模块提供' }}。</p>
        <p>你仍然已登录。保留或合并资料的具体选择由经历模块提供，当前不会自动覆盖。</p>
        <RouterLink to="/profile">去经历库核对</RouterLink><span class="muted"> · 冲突处理页面待模块 B 接入，也可以稍后处理。</span>
      </div>
      <p v-if="transfer.inspectionState === 'STALE'" class="warning-message">资料版本或预检已变化，请重新检查后再确认。</p>
      <p v-if="transfer.transferState === 'BLOCKED_DEPENDENCY'" class="warning-message">经历服务尚未就绪，资料接续尚未完成。可稍后刷新或重新检查。</p>
      <div class="action-row">
        <button v-if="canInspect" class="secondary-button" type="button" :disabled="Boolean(busy)" @click="state.inspect()">{{ transfer.inspectionState === 'STALE' ? '重新预检资料' : '预检资料' }}</button>
        <button v-if="canApply" class="primary-button" type="button" :disabled="Boolean(busy)" @click="state.apply()">确认接续已核对资料</button>
        <button v-if="canRetry" class="secondary-button" type="button" :disabled="Boolean(busy)" @click="state.retry()">重试资料接续</button>
      </div>
    </div>

    <div v-if="intent && intent.intentState !== 'WAITING_LOGIN'" class="module-card">
      <h2>目标岗位接续</h2><p class="status-line">{{ targetStateLabels[intent.targetState] }}</p>
      <p v-if="intent.targetState === 'BLOCKED_DEPENDENCY'" class="warning-message">岗位服务尚未就绪，当前目标尚不可用于生成简历。</p>
      <p v-if="intent.targetState === 'NEEDS_TARGET_SELECTION'" class="warning-message">原岗位已失效或需要重新确认。已完成的经历接续会保留，请在岗位模块重新选择目标。</p>
      <div class="action-row"><button v-if="canContinueTarget" class="primary-button" type="button" :disabled="Boolean(busy)" @click="state.continueTarget()">校验并接续目标岗位</button><RouterLink v-if="intent.targetState === 'NEEDS_TARGET_SELECTION'" to="/jobs">重新选择岗位</RouterLink></div>
    </div>

    <div v-if="readyLocation" class="module-card ready-card"><h2>资料和岗位已就绪</h2><p>点击进入简历工作台。生成、保存和导出仍需要你在工作台确认。</p><RouterLink class="primary-link" :to="readyLocation">继续进入简历工作台</RouterLink></div>
    <p class="footer-links"><RouterLink to="/account">返回账号页</RouterLink><span> · </span><RouterLink to="/jobs">返回岗位选择</RouterLink></p>
  </section>
</template>

<style scoped>
.card-heading, .action-row { display: flex; align-items: center; gap: 14px; flex-wrap: wrap; } .card-heading { justify-content: space-between; } .card-heading h2 { margin: 0; }
.secondary-button { border: 1px solid #b8cdce; border-radius: 6px; background: #fff; color: #315157; padding: 9px 13px; }
.status-line { color: #17654e; font-weight: 650; } .error-message, .warning-message { padding: 12px 14px; border-radius: 6px; font-size: 14px; line-height: 1.8; overflow-wrap: anywhere; }
.error-message { background: #fff0ed; color: #983831; } .warning-message { background: #fff6df; color: #71541d; } .warning-message h3 { margin-top: 0; }
.dependency-list { padding-left: 22px; line-height: 2; } .action-row { margin-top: 20px; } .ready-card { border-color: #b8dcca; background: #eff8f2; }
.primary-link { display: inline-block; padding: 11px 17px; color: #fff; background: #167467; border-radius: 7px; text-decoration: none; } .footer-links { font-size: 14px; }
</style>
