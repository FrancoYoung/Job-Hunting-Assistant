<script setup lang="ts">
import { onMounted, ref, watch } from 'vue'
import { avatarInitial, useAccountAvatar } from '../avatar'
import { useAccountSession } from '../session'
defineProps<{ username: string; large?: boolean }>()
const { image, load } = useAccountAvatar(), session = useAccountSession()
const failed = ref(false)
watch(image, () => { failed.value = false })
watch(session.epoch, () => { void load() })
onMounted(() => { void load() })
</script>
<template>
  <span class="account-avatar" :class="{ large }" aria-hidden="true"><img v-if="image && !failed" :src="image" alt="" @error="failed = true"><span v-else>{{ avatarInitial(username) }}</span></span>
</template>
<style scoped>
.account-avatar { display: inline-grid; place-items: center; width: 40px; height: 40px; flex-shrink: 0; overflow: hidden; border: 2px solid #c5e2d2; border-radius: 50%; background: #e8f5ed; color: #14553d; font-size: 20px; font-weight: 650; line-height: 1; }
.large { width: 80px; height: 80px; font-size: 36px; }img { display: block; width: 100%; height: 100%; object-fit: cover; }
</style>
