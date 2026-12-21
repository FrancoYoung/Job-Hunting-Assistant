<script setup lang="ts">
import { computed } from 'vue'

// Forum entries expose the public author name, never another user's private account picture.
const props = defineProps<{ author: string }>()
const palettes = [
  ['#afdbf4', '#5289ba', '#244769'], ['#ffdfc4', '#df8766', '#964954'],
  ['#ceebde', '#5d9f91', '#215b54'], ['#dfd7fe', '#9583d2', '#494386'],
  ['#f9d3dc', '#c07e92', '#784c68'], ['#f8dfa7', '#d28d47', '#875330'],
]
const seed = computed(() => Array.from(props.author).reduce((n, ch) => (n * 31 + ch.codePointAt(0)!) >>> 0, 0))
const colors = computed(() => palettes[seed.value % palettes.length])
</script>
<template>
  <svg class="forum-avatar" aria-hidden="true" viewBox="0 0 40 40" width="40" height="40">
    <rect width="40" height="40" :fill="colors[0]" />
    <circle cx="26" cy="12" r="6" fill="#fff6cc" />
    <g v-if="seed % 4 === 0">
      <path :fill="colors[1]" d="M0 33 13 13l16 20 9-11 5 18H0Z" />
      <path fill="#fff" d="m9 19 4-6 5 6-4-2-2 2-1-2Z" />
      <path :fill="colors[2]" d="M0 34 8 28l7 3 12-13 13 13v9H0Z" />
    </g>
    <g v-else-if="seed % 4 === 1">
      <path :fill="colors[1]" d="M0 16Q13 21 22 27T40 25V40H0Z" />
      <path :fill="colors[2]" d="M0 33Q12 34 22 24T40 13V40H0Z" />
      <path d="M7 14q3-2 5 2 1-4 4-4" fill="none" :stroke="colors[2]" stroke-width="1.4" />
    </g>
    <g v-else-if="seed % 4 === 2">
      <path :fill="colors[1]" d="M0 25Q15 15 40 25V40H0Z" />
      <path :fill="colors[2]" d="M0 31 7 20l-2 1 6-12 5 12-2-1 5 8 7 2 5-13 6 13 3-1v11H0Z" />
    </g>
    <g v-else>
      <path :fill="colors[1]" d="M0 21H40V40H0Z" />
      <path stroke="#fff6cc" d="M21 24H32M23 27H29M25 30H28" stroke-width="1.3" />
      <path :fill="colors[2]" d="M0 24Q16 36 40 28V40H0Z M15 10v11H7Z" />
    </g>
  </svg>
</template>
<style scoped>
.forum-avatar { flex: none; display: block; border-radius: 50%; }
</style>
