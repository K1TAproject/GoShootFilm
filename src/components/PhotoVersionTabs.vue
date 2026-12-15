<script setup lang="ts">
import type { PhotoVersion } from '../types'

defineProps<{
  modelValue: PhotoVersion
  editCount: number
  labCount: number
  editLabel?: string
  labLabel?: string
}>()

const emit = defineEmits<{
  (event: 'update:modelValue', value: PhotoVersion): void
}>()
</script>

<template>
  <div class="version-tabs" role="tablist" aria-label="图片版本">
    <button
      type="button"
      role="tab"
      :aria-selected="modelValue === 'edit'"
      :class="{ active: modelValue === 'edit' }"
      @click="emit('update:modelValue', 'edit')"
    >
      {{ editLabel || '调色图' }} <span>{{ editCount }}</span>
    </button>
    <button
      type="button"
      role="tab"
      :aria-selected="modelValue === 'lab'"
      :class="{ active: modelValue === 'lab' }"
      @click="emit('update:modelValue', 'lab')"
    >
      {{ labLabel || '原始扫描' }} <span>{{ labCount }}</span>
    </button>
  </div>
</template>

<style scoped>
.version-tabs { display: flex; gap: 12px; }
button { min-height: 44px; }
span { margin-left: 6px; font-variant-numeric: tabular-nums; }
</style>
