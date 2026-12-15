<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import type { Photo, PhotoVersion, LabPreviewState } from '../types'
import { photoImageUrl } from '../utils/photos'
import Glyph from './Glyph.vue'

const props = defineProps<{
  photos: Photo[]
  photoId: number
  version: PhotoVersion
  original: string
  previews: Record<string, LabPreviewState>
  resolve: (photo: Photo, version: PhotoVersion) => Promise<string | undefined>
}>()
const emit = defineEmits<{
  close: [id: number]
  favorite: [photo: Photo]
  request: [photo: Photo, version: PhotoVersion]
}>()
const dialog = ref<HTMLDialogElement>()
const id = ref(props.photoId)
const index = computed(() => props.photos.findIndex(p => p.id === id.value))
const photo = computed(() => props.photos[index.value])
const paired = computed(() => !!(photo.value.labScanPath && photo.value.editScanPath))
const compare = ref(false)
const versions = computed<PhotoVersion[]>(() => compare.value && paired.value ? ['lab', 'edit'] : [props.version])
const strip = computed(() => props.photos.slice(Math.max(0, index.value - 5), index.value + 6))
const sources = ref<Partial<Record<PhotoVersion, string>>>({})
const errors = ref<Partial<Record<PhotoVersion, boolean>>>({})
const revision = ref(0)
watch([id, compare, revision], (_, __, onCleanup) => {
  let current = true
  onCleanup(() => { current = false })
  sources.value = {}
  errors.value = {}
  for (const version of versions.value) {
    props.resolve(photo.value, version).then(path => {
      if (!current) return
      if (path) sources.value[version] = photoImageUrl(path)
      else errors.value[version] = true
    }).catch(() => { if (current) errors.value[version] = true })
  }
}, { immediate: true })
watch(strip, items => {
  for (const item of items) emit('request', item, props.version)
}, { immediate: true })
function step(offset: number) {
  const next = props.photos[index.value + offset]
  if (next) id.value = next.id
}
function label(p: Photo) {
  return p.displayName || String(p.frameNumber ?? '?').padStart(2, '0')
}
onMounted(() => dialog.value?.showModal())
</script>
<template>
  <dialog ref="dialog" aria-label="卷内灯箱" @cancel.prevent="emit('close', id)"
    @keydown.left.prevent="step(-1)" @keydown.right.prevent="step(1)">
    <header class="row">
      <button @click="emit('close', id)"><Glyph name="grid"/> 返回网格</button>
      <strong class="grow ellipsis">{{ label(photo) }}</strong>
      <small>{{ index + 1 }} / {{ photos.length }}</small>
      <button :disabled="!paired" :aria-pressed="paired && compare" @click="compare = !compare">
        {{ paired ? '同帧对照' : '仅' + (version === 'lab' ? original : '调色图') }}
      </button>
      <button aria-label="收藏" :aria-pressed="photo.isFavorite" @click="emit('favorite', photo)"><Glyph name="star" :filled="photo.isFavorite"/></button>
    </header>
    <main class="row">
      <button aria-label="上一张" :disabled="!index" @click="step(-1)">‹</button>
      <section v-for="v in versions" :key="v" class="grow">
        <button v-if="errors[v]" @click="revision++">图片无法读取，重试</button>
        <img v-else-if="sources[v]" :key="sources[v]" :src="sources[v]" :alt="label(photo)" @error="errors[v] = true" />
        <small v-else>正在读取…</small>
        <small>{{ v === 'edit' ? '调色图' : photo.labScanPath?.toLowerCase().endsWith('.cr2') ? 'CR2 内嵌预览' : original + '预览' }}</small>
      </section>
      <button aria-label="下一张" :disabled="index === photos.length-1" @click="step(1)">›</button>
    </main>
    <footer class="row">
      <button v-for="item in strip" :key="item.id" :aria-current="item.id === id" @click="id = item.id">
        <img v-if="previews[version + ':' + item.id]?.previewPath" :src="photoImageUrl(previews[version + ':' + item.id].previewPath)" alt="">
        <span class="ellipsis">{{ label(item) }}</span>
      </button>
    </footer>
  </dialog>
</template>
<style scoped>
dialog { inset: 0; margin: 0; width: 100vw; height: 100vh; max-width: none; max-height: none; background: #0c0d0e; padding: 12px 18px; color: inherit; border: 0; }
dialog[open] { display: grid; grid-template-rows: auto minmax(0,1fr) auto; gap: 12px; }
header button { padding: 8px; }
main, section { height: 100%; min-height: 0; }
main > button { font-size: 36px; padding: 10px; }
section { display: grid; grid-template-rows: minmax(0,1fr) auto; place-items: center; gap: 6px; }
img { width: 100%; height: 100%; object-fit: contain; min-height: 0; }
footer { justify-content: center; }
footer button { width: 88px; min-width: 0; font-size: 12px; padding: 3px; }
footer img { height: clamp(34px, 7vh, 68px); object-fit: cover; }
footer [aria-current=true] { outline: 2px solid; color: var(--accent); }
</style>
