<script setup lang="ts">
import { computed, nextTick, ref, onUnmounted, type ObjectDirective } from 'vue'
import Glyph from './Glyph.vue'
import PhotoLightbox from './PhotoLightbox.vue'
import PhotoVersionTabs from './PhotoVersionTabs.vue'
import type { LabPreviewState, Photo, PhotoVersion } from '../types'
import { photoImageUrl } from '../utils/photos'

const props = defineProps<{
  photos: Photo[]
  version: PhotoVersion
  previews: Record<string, LabPreviewState>
  imageErrors: Record<string, string>
  busy: boolean
  labLabel?: string
  editLabel?: string
  resolve: (photo: Photo, version: PhotoVersion) => Promise<string | undefined>
}>()

const emit = defineEmits<{
  (event: 'directory'): void
  (event: 'update:version', version: PhotoVersion): void
  (event: 'favorite', photo: Photo): void
  (event: 'delete', photoId: number): void
  (event: 'image-error', photo: Photo, version: PhotoVersion): void
  (event: 'request-preview', photo: Photo, version: PhotoVersion): void
  (event: 'retry-preview', photo: Photo, version: PhotoVersion): void
}>()

const sortedPhotos = computed(() => props.photos
  .filter(photo => props.version === 'edit' ? photo.editScanPath : photo.labScanPath)
  .sort((a, b) => {
    if (a.displayName || b.displayName) return (a.displayName || '').localeCompare(b.displayName || '') || a.id - b.id
    return (a.frameNumber ?? 1000) - (b.frameNumber ?? 1000) || a.id - b.id
  }))

function photoLabel(photo: Photo) {
  return photo.displayName || String(photo.frameNumber ?? '?').padStart(2, '0')
}

function versionLabel(version = props.version) {
  return version === 'lab' ? (props.labLabel || '原始扫描预览') : (props.editLabel || '调色图')
}

function previewKey(photo: Photo, version = props.version) {
  return `${version}:${photo.id}`
}

function previewFor(photo: Photo) {
  return props.previews[previewKey(photo)]
}

function sourceFor(photo: Photo) {
  return previewFor(photo)?.previewPath
}

function errorFor(photo: Photo) {
  return previewFor(photo)?.error || props.imageErrors[previewKey(photo)]
}

interface PreviewRequest {
  photo: Photo
  version: PhotoVersion
}

const observedRequests = new WeakMap<Element, PreviewRequest>()
const previewObserver = typeof IntersectionObserver === 'undefined'
  ? null
  : new IntersectionObserver(entries => {
      for (const entry of entries) {
        if (!entry.isIntersecting) continue
        const request = observedRequests.get(entry.target)
        if (!request) continue
        requestPreview(request)
        previewObserver?.unobserve(entry.target)
      }
    }, { rootMargin: '120px 0px' })

function requestPreview(request: PreviewRequest) {
  const key = previewKey(request.photo, request.version)
  const state = props.previews[key]
  if (state?.loading || state?.previewPath || state?.error) return
  emit('request-preview', request.photo, request.version)
}

const vRequestPreview: ObjectDirective<HTMLElement, PreviewRequest> = {
  mounted(element, binding) {
    observedRequests.set(element, binding.value)
    if (previewObserver) previewObserver.observe(element)
    else requestPreview(binding.value)
  },
  updated(element, binding) {
    observedRequests.set(element, binding.value)
    const previous = binding.oldValue
    const key = previewKey(binding.value.photo, binding.value.version)
    if (previous && previewKey(previous.photo, previous.version) === key && props.previews[key]) return
    if (previewObserver) previewObserver.observe(element)
    else requestPreview(binding.value)
  },
  unmounted(element) {
    previewObserver?.unobserve(element)
    observedRequests.delete(element)
  },
}

onUnmounted(() => previewObserver?.disconnect())

const opened = ref<number>()
function closeViewer(id: number) {
  opened.value = undefined
  nextTick(() => {
    const frame = document.getElementById('frame-' + id)
    frame?.scrollIntoView({ block: 'nearest' })
    frame?.querySelector('button')?.focus({ preventScroll: true })
  })
}
</script>

<template>
  <div class="toolbar">
    <PhotoVersionTabs :model-value="version" :lab-label="labLabel"
      :edit-count="photos.filter(p => p.editScanPath).length" :lab-count="photos.filter(p => p.labScanPath).length"
      @update:model-value="emit('update:version', $event)" />
    <span class="grow"></span>
    <button :disabled="busy || !sortedPhotos.length" @click="emit('directory')"><Glyph name="folder"/> 打开目录</button>
    <Glyph name="grid" class="accent"/>
    <button title="灯箱" aria-label="灯箱" :disabled="!sortedPhotos.length" @click="opened = sortedPhotos[0].id"><Glyph name="viewer"/></button>
  </div>
  <PhotoLightbox v-if="opened != null" :photo-id="opened" :photos="sortedPhotos" :version="version" :previews="previews"
    :original="labLabel || '扫描'" :resolve="resolve" @close="closeViewer" @favorite="emit('favorite', $event)"
    @request="(photo, v) => emit('request-preview', photo, v)" />
  <div v-if="sortedPhotos.length === 0" class="empty-state">当前版本还没有可显示的影像。</div>
  <div v-else class="photo-grid">
    <article
      v-for="photo in sortedPhotos"
      :key="photo.id"
      v-request-preview="{ photo, version }"
      :id="'frame-' + photo.id"
    >
      <div class="photo-frame">
        <button
          v-if="sourceFor(photo) && !errorFor(photo)"
          type="button"
          class="image-button"
          :aria-label="`打开 ${photoLabel(photo)} ${versionLabel()}大图`"
          @click="opened = photo.id"
        >
          <img
            :src="photoImageUrl(sourceFor(photo))"
            :alt="`${photoLabel(photo)} ${versionLabel()}`"
            loading="lazy"
            decoding="async"
            fetchpriority="low"
            @error="emit('image-error', photo, version)"
          />
        </button>

        <div v-else-if="previewFor(photo)?.loading" class="photo-state">
          <span class="spinner"></span>
          <small>正在读取缩略图…</small>
        </div>

        <div v-else-if="errorFor(photo)" class="photo-state error-state">
          <strong>图片无法读取</strong>
          <small>{{ errorFor(photo) }}</small>
          <button type="button" @click="emit('retry-preview', photo, version)">重试预览</button>
        </div>

        <div v-else class="photo-state">
          <small>等待读取…</small>
        </div>

      </div>
      <div class="row photo-caption">
        <span class="grow ellipsis" :title="photoLabel(photo)">{{ photoLabel(photo) }}</span>
        <small v-if="!photo.editScanPath">仅{{ labLabel || '扫描' }}</small>
        <small v-else-if="!photo.labScanPath">仅调色</small>
        <button :aria-pressed="photo.isFavorite" :disabled="busy" aria-label="收藏" @click="emit('favorite', photo)">
          <Glyph name="star" :filled="photo.isFavorite"/>
        </button>
        <button class="delete-photo" :disabled="busy" :aria-label="'删除照片记录 ' + photoLabel(photo)"
          title="删除照片记录" @click="emit('delete', photo.id)">
          <Glyph name="trash"/>
        </button>
      </div>
    </article>
  </div>
</template>
<style scoped>
.photo-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(min(100%, 246px), 1fr)); gap: 8px 14px; padding-top: 14px; }
article { min-width: 0; }
.photo-frame { display: grid; aspect-ratio: 1.8; border-radius: 3px; background: #0c0d0e; overflow: hidden; position: relative; }
.image-button, .photo-state { position: absolute; inset: 0; }
.image-button:focus-visible { outline-offset: -3px; }
.image-button:hover { opacity: .86; }
img { width: 100%; height: 100%; object-fit: cover; }
.photo-state { display: grid; place-content: center; gap: 6px; overflow: auto; text-align: center; overflow-wrap: anywhere; }
.photo-state button { color: var(--accent); }
.photo-caption { font: 14px Consolas, monospace; gap: 4px; }
.photo-caption button { min-width: 28px; min-height: 30px; }
.delete-photo { color: var(--app-text-muted); margin-left: 4px; border-radius: 4px; }
.delete-photo:is(:hover, :focus-visible):not(:disabled) { color: var(--app-danger); background: #412428; }
</style>
