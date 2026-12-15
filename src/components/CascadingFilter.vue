<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref } from 'vue'

interface CascadingFilterOption {
  value: string
  label: string
  items: Array<{ value: string; label: string }>
}

const props = withDefaults(defineProps<{
  modelGroup: string
  modelItem?: string
  options: CascadingFilterOption[]
  label: string
  allLabel: string
  childAllLabel?: string
  alignEnd?: boolean
  single?: boolean
}>(), {
  modelItem: '',
  childAllLabel: '',
  alignEnd: false,
  single: false,
})

const emit = defineEmits<{
  'update:modelGroup': [value: string]
  'update:modelItem': [value: string]
}>()

const root = ref<HTMLElement>()
const isOpen = ref(false)
const activeGroup = ref('')

const visibleGroup = computed(() => props.options.find(option => option.value === activeGroup.value))
const selectedLabel = computed(() => {
  const group = props.options.find(option => option.value === props.modelGroup)
  if (!group) return props.allLabel
  if (props.single) return group.label
  const item = group.items.find(option => option.value === props.modelItem)
  return item ? `${group.label} · ${item.label}` : `${group.label} · ${props.childAllLabel}`
})

function toggle() {
  isOpen.value = !isOpen.value
  if (isOpen.value) activeGroup.value = props.modelGroup || props.options[0]?.value || ''
}

function chooseAll() {
  emit('update:modelGroup', '')
  emit('update:modelItem', '')
  isOpen.value = false
}

function chooseGroup(group: string) {
  emit('update:modelGroup', group)
  emit('update:modelItem', '')
  isOpen.value = false
}

function chooseItem(group: string, item: string) {
  emit('update:modelGroup', group)
  emit('update:modelItem', item)
  isOpen.value = false
}

function handlePointerDown(event: PointerEvent) {
  if (!root.value?.contains(event.target as Node)) isOpen.value = false
}

function handleKeydown(event: KeyboardEvent) {
  if (event.key === 'Escape') isOpen.value = false
}

onMounted(() => {
  document.addEventListener('pointerdown', handlePointerDown)
  document.addEventListener('keydown', handleKeydown)
})

onUnmounted(() => {
  document.removeEventListener('pointerdown', handlePointerDown)
  document.removeEventListener('keydown', handleKeydown)
})
</script>

<template>
  <div ref="root" class="cascading-filter">
    <button
      type="button"
      class="filter-trigger"
      :aria-label="label"
      aria-haspopup="dialog"
      :aria-expanded="isOpen"
      @click="toggle"
    >
      <span>{{ selectedLabel }}</span>
      <svg viewBox="0 0 16 16" aria-hidden="true">
        <path d="m4 6 4 4 4-4" />
      </svg>
    </button>

    <div
      v-if="isOpen"
      class="filter-menu"
      :class="{ 'align-end': alignEnd, single }"
      role="dialog"
      :aria-label="label"
    >
      <div class="group-list" aria-label="第一层选项">
        <button type="button" :class="{ selected: !modelGroup }" @click="chooseAll">
          {{ allLabel }}
        </button>
        <button
          v-for="option in options"
          :key="option.value"
          type="button"
          :class="{ selected: single ? modelGroup === option.value : activeGroup === option.value }"
          @click="single ? chooseGroup(option.value) : activeGroup = option.value"
        >
          {{ option.label }}
        </button>
      </div>

      <div v-if="visibleGroup && !single" class="item-list" aria-label="第二层选项">
        <div class="item-heading">{{ visibleGroup.label }}</div>
        <button type="button" :class="{ selected: modelGroup === visibleGroup.value && !modelItem }" @click="chooseGroup(visibleGroup.value)">
          {{ childAllLabel }}
        </button>
        <button
          v-for="item in visibleGroup.items"
          :key="item.value"
          type="button"
          :class="{ selected: modelGroup === visibleGroup.value && modelItem === item.value }"
          @click="chooseItem(visibleGroup.value, item.value)"
        >
          {{ item.label }}
        </button>
      </div>
    </div>
  </div>
</template>

<style scoped>
.cascading-filter {
  position: relative;
  min-width: 0;
}

.filter-trigger {
  width: 100%;
  min-width: 0;
  height: 38px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  border: 1px solid #303847;
  border-radius: 7px;
  background: #11151c;
  color: #d7dee9;
  padding: 0 11px;
  font: inherit;
  text-align: left;
  cursor: pointer;
}

.filter-trigger:hover,
.filter-trigger:focus-visible {
  border-color: #59667a;
  outline: none;
}

.filter-trigger:focus-visible {
  box-shadow: 0 0 0 2px rgba(167, 139, 250, 0.24);
}

.filter-trigger span {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.filter-trigger svg {
  width: 14px;
  flex: 0 0 14px;
  fill: none;
  stroke: #8290a3;
  stroke-linecap: round;
  stroke-linejoin: round;
  stroke-width: 1.5;
}

.filter-menu {
  position: absolute;
  z-index: 20;
  top: calc(100% + 7px);
  left: 0;
  width: min(440px, calc(100vw - 64px));
  max-height: min(420px, calc(100vh - 160px));
  display: grid;
  grid-template-columns: minmax(120px, 0.8fr) minmax(170px, 1.2fr);
  overflow: hidden;
  border: 1px solid var(--app-border);
  border-radius: 10px;
  background: var(--app-surface);
  box-shadow: 0 14px 30px rgba(0, 0, 0, 0.32);
}

.filter-menu.align-end {
  right: 0;
  left: auto;
}

.filter-menu.single {
  width: min(260px, calc(100vw - 64px));
  grid-template-columns: minmax(0, 1fr);
}

.filter-menu.single .group-list {
  border-right: 0;
}

.group-list,
.item-list {
  min-width: 0;
  overflow-y: auto;
  padding: 7px;
}

.group-list {
  border-right: 1px solid var(--app-border);
  background: var(--app-bg);
}

.group-list button,
.item-list button {
  width: 100%;
  min-height: 34px;
  border: 0;
  border-radius: 6px;
  background: transparent;
  color: #c7d0dc;
  padding: 7px 9px;
  font: inherit;
  text-align: left;
  cursor: pointer;
}

.group-list button:hover,
.group-list button:focus-visible,
.item-list button:hover,
.item-list button:focus-visible {
  background: var(--app-surface-hover);
  color: #f1f5f9;
  outline: none;
}

.group-list button.selected,
.item-list button.selected {
  background: var(--selection);
  color: var(--accent);
}

.item-heading {
  padding: 6px 9px 8px;
  color: var(--app-text-muted);
  font-size: 11px;
}

@media (max-width: 520px) {
  .filter-menu,
  .filter-menu.align-end {
    right: auto;
    left: 0;
    width: min(360px, calc(100vw - 48px));
    grid-template-columns: minmax(100px, 0.8fr) minmax(140px, 1.2fr);
  }
}
</style>
