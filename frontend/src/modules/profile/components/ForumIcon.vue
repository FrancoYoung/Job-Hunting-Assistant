<script setup lang="ts">
const paths = {
  all: 'M3 3h7v7H3z M14 3h7v7h-7z M3 14h7v7H3z M14 14h7v7h-7z',
  resume: 'M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8z M14 2v6h6 M8 12h8 M8 16h6',
  interview: 'M3 4h13v10H8l-5 4z M9 17h8l4 4V9h-2 M7 8h5',
  work: 'M5 7h14a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V9a2 2 0 0 1 2-2Z M8 7V5a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2v2 M3 12q9 4 18 0 M12 13v3',
  question: 'M22 12a10 10 0 1 1-20 0 10 10 0 1 1 20 0 M9 9a3 3 0 1 1 5 2.2c-1.5 1.1-2 1.4-2 2.8 M12 17h.01',
  person: 'M16 7a4 4 0 1 1-8 0 4 4 0 1 1 8 0 M4 21v-1a6 6 0 0 1 6-6h4a6 6 0 0 1 6 6v1',
  bell: 'M18.5 9a6.5 6.5 0 1 0-13 0c0 5-2.5 6-2.5 8h18c0-2-2.5-3-2.5-8 M10 20a2.3 2.3 0 0 0 4 0',
  posts: 'M17 3h3a1 1 0 0 1 1 1v3L10 18l-5 1 1-5z M15 5l4 4 M3 6v15h15',
  bookmark: 'M6 21V5a2 2 0 0 1 2-2h8a2 2 0 0 1 2 2v16l-6-4z',
  shield: 'M12 2 4 5v6q0 7 8 11 8-4 8-11V5z M9 12l2 2 4-4',
  search: 'M18 10.5a7.5 7.5 0 1 1-15 0 7.5 7.5 0 1 1 15 0 M16 16l5 5',
  plus: 'M12 5v14 M5 12h14',
  close: 'M6 6l12 12 M6 18 18 6',
  refresh: 'M20 5v5h-5 M4 19v-5h5 M20 10a8.3 8.3 0 0 0-15-3 M4 14a8.3 8.3 0 0 0 15 3',
  like: 'M3 10h4v11H3z M7 10c3-3 4-5 4-8 4 0 4 4 3 7h5c2 0 2.5 1 2 3l-1.5 7a2.5 2.5 0 0 1-2.5 2h-6l-4-1',
  reply: 'M21 11.5a9 9 0 0 1-9 9 10 10 0 0 1-4.5-1L3 21l1.4-4.8A9 9 0 1 1 21 11.5Z',
  back: 'M20 12H4 M11 5l-7 7 7 7',
  link: 'M10 13a4 4 0 0 0 6 0l4-4a4 4 0 0 0-6-6l-2 2 M14 11a4 4 0 0 0-6 0l-4 4a4 4 0 0 0 6 6l2-2',
}
defineProps<{ name: keyof typeof paths; filled?: boolean }>()
</script>
<template>
  <svg viewBox="0 0 24 24" width="18" height="18" :fill="filled ? 'currentColor' : 'none'"
    stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
    <path :d="paths[name]" />
  </svg>
</template>
