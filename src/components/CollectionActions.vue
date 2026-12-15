<script setup lang="ts">
import type { PhotoVersion } from '../types'
import Glyph from './Glyph.vue'

defineProps<{ version: PhotoVersion; busy: boolean; available: boolean; original: string }>()
defineEmits<{ edit: []; remove: []; import: [version: PhotoVersion] }>()
</script>
<template>
  <div class="row">
    <button class="secondary-btn" :disabled="busy" @click="$emit('edit')"><Glyph name="edit"/> 编辑</button>
    <div class="split">
      <button class="primary-btn" :disabled="busy || !available" :title="available ? '' : '请先在设置中选择图库'"
        @click="$emit('import', version)">导入{{ version === 'edit' ? '调色图' : original }}</button>
      <details @focusout="!($event.currentTarget as Element).contains($event.relatedTarget as Node) && (($event.currentTarget as HTMLDetailsElement).open = false)">
        <summary aria-label="其他操作" title="其他操作">•••</summary>
        <div @click="($event.currentTarget as HTMLElement).closest('details')!.open = false">
          <button :disabled="busy || !available" @click="$emit('import', version === 'edit' ? 'lab' : 'edit')">导入{{ version === 'edit' ? original : '调色图' }}</button>
          <button class="danger-btn" :disabled="busy" @click="$emit('remove')">{{ original === '原图' ? '删除相册' : '删除拍摄卷' }}</button>
        </div>
      </details>
    </div>
  </div>
</template>
<style scoped>
.split { display: flex; align-items: center; gap: 6px; }
details { position: relative; }
summary { list-style: none; padding: 10px; cursor: pointer; }
details div { position: absolute; z-index: 4; right: 0; display: grid; padding: 6px; background: var(--app-surface); border: 1px solid var(--app-border-strong); border-radius: 5px; }
details button { padding: 10px; }
</style>
