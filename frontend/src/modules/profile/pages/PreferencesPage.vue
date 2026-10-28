<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import ProfileLayout from '../components/ProfileLayout.vue'
import DraftActions from '../components/DraftActions.vue'
import { useProfileDraft } from '../composables/useProfileDraft'
const { state, touch } = useProfileDraft()
function edit() { state.document.preferences.confirmed = false; touch() }
function split(value: string) { return [...new Set(value.split(/[，,、\n]/).map(v => v.trim()).filter(Boolean))] }
const directions = ref(state.document.preferences.directions.join('，'))
const cities = ref(state.document.preferences.cities.join('，'))
watch(() => state.document, doc => { directions.value = doc.preferences.directions.join('，'); cities.value = doc.preferences.cities.join('，') })
function updateDirections() { state.document.preferences.directions = split(directions.value); edit() }
function updateCities() { state.document.preferences.cities = split(cities.value); edit() }
const date = computed({ get: () => state.document.preferences.availableFrom ?? '', set: (value: string) => { state.document.preferences.availableFrom = value || null; edit() } })
function months(event: Event) {
  const value = (event.target as HTMLInputElement).value
  state.document.preferences.internshipMonths = value === '' ? null : Number(value); edit()
}
</script>
<template>
  <ProfileLayout title="求职偏好" description="提供你确定的条件。选填字段留空时，不会被当作默认偏好。">
    <div class="card">
      <h2>希望寻找什么机会</h2>
      <div class="grid">
        <label class="full">期望岗位方向（至少一项）<input v-model="directions" maxlength="2000" placeholder="例如：前端开发，软件测试" @input="updateDirections"><span class="small">多个方向用逗号或顿号分隔，最多 20 项。</span></label>
        <label class="full">期望城市（选填）<input v-model="cities" maxlength="2000" placeholder="留空表示尚未指定" @input="updateCities"></label>
        <label>求职类型（选填）<select v-model="state.document.preferences.jobType" @change="edit"><option :value="null">尚未指定</option><option value="INTERNSHIP">实习</option><option value="CAMPUS">校招</option></select></label>
        <label>最早到岗时间（选填）<input v-model="date" type="date"></label>
        <label>实习时长（月，选填）<input :value="state.document.preferences.internshipMonths ?? ''" type="number" min="1" max="36" step="1" @input="months"></label>
      </div>
      <label class="check"><input v-model="state.document.preferences.confirmed" type="checkbox" @change="touch">我已核对并确认以上求职偏好</label>
    </div>
    <DraftActions />
  </ProfileLayout>
</template>
