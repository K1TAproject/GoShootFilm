<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import bounds from '../data/film-art/film-bounds.json'
import { filmImagePath, FILM_PLACEHOLDER_PATH } from '../utils/films'

const props = defineProps<{ brand: string; name: string }>()
const src = computed(() => filmImagePath(props.brand, props.name))
const failed = ref(false)
watch(src, () => { failed.value = false })
// Source dimensions followed by the visible packaging rectangle, in original pixels.
const crop = computed(() => {
  const key = src.value.split('/').pop()?.replace(/\.png$/, '')
  return key && (bounds as Record<string, number[]>)[key]
})
</script>

<template>
  <div class="artwork">
    <svg v-if="crop && !failed" :viewBox="crop.slice(2).join(' ')" aria-hidden="true">
      <image :href="src" :width="crop[0]" :height="crop[1]" @error="failed = true" />
    </svg>
    <img v-else :src="failed ? FILM_PLACEHOLDER_PATH : src" alt="" @error="failed = true">
  </div>
</template>
<style scoped>
.artwork { background: #0f1119; display: grid; place-items: center; overflow: hidden; border-radius: 4px; }
svg, img { width: 86%; height: 86%; object-fit: contain; min-height: 0; }
</style>
