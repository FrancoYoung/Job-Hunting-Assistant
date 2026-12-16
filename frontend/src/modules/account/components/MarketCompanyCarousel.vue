<script setup lang="ts">
import { ref } from 'vue'
import { RouterLink } from 'vue-router'
import { CompanyLogo, getCompanyProfile, type MarketCompany } from '@/modules/jobs'

const props = defineProps<{ companies: MarketCompany[] }>()
const active = ref(0)
const track = ref<HTMLElement | null>(null)

function goTo(index: number) {
  const count = props.companies.length
  if (!count || !track.value) return
  const next = (index + count) % count
  const card = track.value.children[next] as HTMLElement | undefined
  if (!card) return
  track.value.scrollTo({ left: card.offsetLeft, behavior: window.matchMedia('(prefers-reduced-motion: reduce)').matches ? 'instant' : 'smooth' })
}

function updateActive() {
  const el = track.value
  if (!el || el.children.length < 2) return
  const stride = (el.children[1] as HTMLElement).offsetLeft
  if (stride) active.value = Math.max(0, Math.min(props.companies.length - 1, Math.round(el.scrollLeft / stride)))
}

function stepWithKeyboard(direction: number) {
  track.value?.focus({ preventScroll: true })
  goTo(active.value + direction)
}
</script>
<template>
  <section class="employers glass-surface" aria-label="招聘企业" aria-roledescription="轮播">
    <header class="employer-heading">
      <h2>招聘企业</h2>
      <div v-if="companies.length > 1" class="employer-arrows">
        <button type="button" aria-label="上一家企业" aria-controls="company-track" @click="goTo(active - 1)"><i class="chevron previous" aria-hidden="true"></i></button>
        <button type="button" aria-label="下一家企业" aria-controls="company-track" @click="goTo(active + 1)"><i class="chevron" aria-hidden="true"></i></button>
      </div>
    </header>
    <div v-if="companies.length" id="company-track" ref="track" class="company-track" :class="{ multiple: companies.length > 1 }"
      :tabindex="companies.length > 1 ? 0 : -1" role="group" aria-label="企业卡片，可用左右方向键切换"
      @scroll.passive="updateActive" @keydown.left.prevent="stepWithKeyboard(-1)" @keydown.right.prevent="stepWithKeyboard(1)">
      <article v-for="(company, i) in companies" :key="company.name" class="company-slide glass-surface" :aria-hidden="i !== active">
        <CompanyLogo :name="company.name" :brand="getCompanyProfile(company.name)?.logo" />
        <div class="company-facts">
          <div class="company-identity"><h3 :title="company.name">{{ company.name }}</h3><span v-if="getCompanyProfile(company.name)?.industry">{{ getCompanyProfile(company.name)?.industry }}</span></div>
          <p :title="company.exampleTitle">{{ company.exampleTitle }}</p>
          <RouterLink :tabindex="i === active ? 0 : -1" :aria-label="company.name + '，查看 ' + company.jobCount + ' 个职位'"
            :to="{ path: '/jobs/recruitment', query: { company: company.name, tab: 'jobs' } }">查看 {{ company.jobCount }} 个职位 <span aria-hidden="true">→</span></RouterLink>
        </div>
      </article>
    </div>
    <slot v-else />
    <div v-if="companies.length > 1" class="employer-dots">
      <button v-for="(company, i) in companies" :key="company.name" type="button" :aria-label="'展示' + company.name"
        :aria-current="i === active ? 'true' : undefined" @click="goTo(i)"><span></span></button>
    </div>
    <span v-if="companies.length" class="market-sr-only" aria-live="polite">当前展示{{ companies[active]?.name }}</span>
  </section>
</template>
