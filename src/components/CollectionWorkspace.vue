<script setup lang="ts">
import { ref, watch, nextTick } from 'vue'
import Glyph from './Glyph.vue'

const props = defineProps<{
  title: string
  create: string
  total: number
  count: number
  selected?: number
  listing: boolean
  locked: boolean
  error: string
  info: string
  loading: boolean
}>()
defineEmits<{ add: []; clear: [] }>()
const descending = defineModel<boolean>('descending', { default: true })
const list = ref<HTMLElement>()
const desk = ref<HTMLElement>()
const filtering = ref(false)
watch([() => props.selected, () => props.listing], async () => {
  await nextTick()
  desk.value?.scrollTo(0, 0)
  list.value?.querySelector('[aria-current=true]')?.scrollIntoView({ block: 'nearest' })
})
</script>
<template>
  <section class="workspace" :class="{ listing }">
    <aside class="rail" :inert="locked">
      <div class="rail-head">
        <div class="row">
          <h1>{{ title }}</h1><small class="grow">{{ count }}</small>
          <button class="primary-btn" @click="$emit('add')"><Glyph name="plus"/> {{ create }}</button>
        </div>
        <div class="row">
          <button class="secondary-btn" :aria-expanded="filtering" :aria-pressed="count !== total" @click="filtering = !filtering">
            <Glyph name="filter"/> 筛选 {{ count !== total ? '·' : '⌄' }}
          </button>
          <span class="grow"></span>
          <button class="muted" @click="descending = !descending">拍摄月份 {{ descending ? '↓' : '↑' }}</button>
        </div>
        <div v-if="filtering" class="filter-sheet" @keydown.esc="filtering = false">
          <div class="filter-panel" @click="($event.target as Element).closest('.primary-btn,.secondary-btn') && (filtering = false)">
            <slot name="filters" />
          </div>
        </div>
      </div>
      <div ref="list" class="rail-body">
        <slot name="list" />
        <div v-if="!count && !loading" class="empty-state">{{ total ? '没有符合条件的记录' : '暂无' + title }}</div>
        <div v-if="listing && error" class="compact feedback-error">{{ error }}</div>
      </div>
      <small class="rail-foot">全部 {{ total }} {{ title === '拍摄卷' ? '卷' : '个相册' }}</small>
    </aside>
    <div ref="desk" class="desk">
      <div v-if="error || info" class="row" :class="error ? 'feedback-error' : 'feedback-info'" role="status">
        <span class="grow">{{ error || info }}</span><button aria-label="关闭提示" @click="$emit('clear')">×</button>
      </div>
      <div v-else-if="loading" class="muted" role="status">读取中…</div>
      <slot/>
    </div>
  </section>
</template>
<style scoped>
.filter-sheet {
  position: fixed;
  left: 16px;
  top: 174px;
  width: min(620px, calc(100vw - 32px));
  padding: 16px;
  background: var(--app-surface);
  border: 1px solid var(--app-border-strong);
  box-shadow: 0 10px 30px #0006;
  border-radius: 6px;
  z-index: 30;
}
.filter-panel :deep(.filter-menu.single) { width: 230px; }
.filter-panel :deep(.filter-menu) { max-height: calc(100vh - 330px); width: min(400px, calc(100vw - 250px)); }
</style>
