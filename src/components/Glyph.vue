<script setup lang="ts">
const paths = {
  film: 'M3 3h18v18H3zM7 3v18M17 3v18M3 8h4m10 0h4M3 16h4m10 0h4M3 12h18',
  albums: 'M7 3h14v14H7zM7 14l6-6 8 8M4 7H3v14h14v-1M16 6h1',
  stock: 'M5 7h14v3l2 2v9H3v-9l2-2zM6 3h12M4 12h16',
  camera: 'M2 7h5l2-3h6l2 3h5v13H2zM16 13a4 4 0 1 1-8 0 4 4 0 1 1 8 0',
  chart: 'M4 20v-5m5 5v-9m5 9v-6m5 6V9M2 11l7-7 5 5 7-7',
  phone: 'M6 2h12v20H6zM11 19h2',
  settings: 'M10 2h4l1 3 2 1 3-1 2 4-2 2v2l2 2-2 4-3-1-2 1-1 3h-4l-1-3-2-1-3 1-2-4 2-2v-2L2 9l2-4 3 1 2-1zM16 12a4 4 0 1 1-8 0 4 4 0 1 1 8 0',
  trash: 'M3 6h18M9 6V3h6v3M5 6l1 15h12l1-15M10 10v7M14 10v7',
  star: 'M12 2l3 6.5 7 1-5 5 1.2 7L12 18l-6.2 3.5 1.2-7-5-5 7-1z',
  filter: 'M3 6h18M3 12h18M3 18h18M7 4v4m9 2v4M9 16v4',
  folder: 'M3 18V5h7l2 3h8v3M3 19l3-8h16l-3 8z',
  edit: 'M3 21l1-5L17 3l4 4L8 20zM14 6l4 4',
  plus: 'M4 12h16M12 4v16',
  grid: 'M3 3h18v18H3zM3 12h18M12 3v18',
  viewer: 'M7 4h14v16H7zM3 6v12',
}
defineProps<{ name: keyof typeof paths; filled?: boolean }>()
</script>
<template>
  <svg width="17" height="17" viewBox="0 0 24 24" aria-hidden="true"
    :fill="filled ? 'currentColor' : 'none'" stroke="currentColor" stroke-width="1.6" stroke-linejoin="round" stroke-linecap="round">
    <path :d="paths[name]" />
  </svg>
</template>
