<script setup lang="ts">
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import { invoke } from '@tauri-apps/api/core'
import { onBeforeRouteLeave, onBeforeRouteUpdate, useRoute, useRouter } from 'vue-router'
import CascadingFilter from '../components/CascadingFilter.vue'
import FilmArtwork from '../components/FilmArtwork.vue'
import RollCover from '../components/RollCover.vue'
import type { Film, RollSummary } from '../types'
import { errorMessage as formatError } from '../utils/errors'
import {
  compactFilmTypeLabel,
  FILM_TARGET_STATUSES,
  FILM_TYPES,
  filmDisplayName,
  filmTargetStatusLabel,
} from '../utils/films'

const filmTypes = FILM_TYPES
const targetStatuses = FILM_TARGET_STATUSES
const route = useRoute()
const router = useRouter()

const films = ref<Film[]>([])
const rolls = ref<RollSummary[]>([])
const currentView = ref<'grid' | 'detail'>('grid')

const draftBrand = ref('')
const draftType = ref('')
const draftShotStatus = ref('')
const activeBrand = ref('')
const activeType = ref('')
const activeShotStatus = ref('')

const selectedFilm = ref<Film | null>(null)
const editSnapshot = ref<Film | null>(null)
const relatedRolls = ref<RollSummary[]>([])
const isEditing = ref(false)
const isLoading = ref(false)
const isBusy = ref(false)
const visibleError = ref('')

const emit = defineEmits<{
  (e: 'jump-to-roll', rollId: number): void
}>()

async function fetchData() {
  isLoading.value = true
  visibleError.value = ''
  try {
    const [filmData, rollData] = await Promise.all([
      invoke<Film[]>('get_films'),
      invoke<RollSummary[]>('get_rolls')
    ])
    films.value = filmData
    rolls.value = rollData
    if (selectedFilm.value) {
      const updated = films.value.find(film => film.id === selectedFilm.value?.id)
      if (updated) {
        selectedFilm.value = { ...updated }
        relatedRolls.value = rolls.value.filter(roll => roll.filmId === updated.id)
      }
    }
  } catch (err) {
    console.error('Failed to fetch films:', err)
    visibleError.value = formatError(err, '无法读取胶片数据')
  } finally {
    isLoading.value = false
  }
}

const availableBrands = computed(() => {
  return Array.from(new Set(films.value.map(film => film.brand))).sort()
})

const availableTypes = computed(() => {
  return Array.from(new Set([...filmTypes, ...films.value.map(film => film.type)]))
})

const brandFilterOptions = computed(() => availableBrands.value.map(brand => ({ value: brand, label: brand, items: [] })))
const typeFilterOptions = computed(() => availableTypes.value.map(type => ({ value: type, label: compactFilmTypeLabel(type), items: [] })))
const shotStatusFilterOptions = [
  { value: 'shot', label: '已拍摄', items: [] },
  { value: 'unshot', label: '未拍摄', items: [] },
]

// “已拍摄”只由关联 Roll 决定；Set 同时避免每张卡片重复扫描全部 Rolls。
const shotFilmIds = computed(() => new Set(rolls.value.map(roll => roll.filmId)))

const search = ref('')
const sortByCount = ref(false)
const counts = computed(() => {
  const map = new Map<number, number>()
  for (const roll of rolls.value) map.set(roll.filmId, (map.get(roll.filmId) || 0) + 1)
  return map
})
const filteredFilms = computed(() => {
  return films.value.filter(film => {
    const matchBrand = activeBrand.value ? film.brand === activeBrand.value : true
    const matchType = activeType.value ? film.type === activeType.value : true
    const shot = isFilmShot(film.id)
    const matchShotStatus = activeShotStatus.value === 'shot'
      ? shot
      : activeShotStatus.value === 'unshot'
        ? !shot
        : true
    return matchBrand && matchType && matchShotStatus && displayName(film).toLowerCase().includes(search.value.trim().toLowerCase())
  }).sort((a, b) => sortByCount.value ? (counts.value.get(b.id) || 0) - (counts.value.get(a.id) || 0) : displayName(a).localeCompare(displayName(b)))
})

function applyFilters() {
  activeBrand.value = draftBrand.value
  activeType.value = draftType.value
  activeShotStatus.value = draftShotStatus.value
}

watch(filteredFilms, items => {
  if (!isEditing.value && selectedFilm.value && !items.some(item => item.id === selectedFilm.value?.id)) {
    void backToGrid()
  }
})

function resetFilters() {
  search.value = ''
  draftBrand.value = ''
  draftType.value = ''
  draftShotStatus.value = ''
  activeBrand.value = ''
  activeType.value = ''
  activeShotStatus.value = ''
}

function isFilmShot(filmId: number) {
  return shotFilmIds.value.has(filmId)
}

function displayName(film: Pick<Film, 'brand' | 'name'>) {
  return filmDisplayName(film.brand, film.name)
}

function createFilm() {
  selectedFilm.value = { id: 0, brand: '', name: '', iso: 400, type: 'Color Negative', targetStatus: 'unshot' }
  currentView.value = 'detail'
  editSnapshot.value = null
  isEditing.value = true
}

function canLeaveForm() {
  return !(isEditing.value) || confirm('放弃未保存的编辑并离开？')
}
onBeforeRouteLeave(() => !(isBusy.value) && canLeaveForm())
onBeforeRouteUpdate(canLeaveForm)

async function viewFilmDetail(film: Film, updateRoute = true) {
  selectedFilm.value = { ...film }
  relatedRolls.value = rolls.value.filter(roll => roll.filmId === film.id)
  isEditing.value = false
  currentView.value = 'detail'
  await nextTick()
  document.querySelector('.stock[aria-current=true]')?.scrollIntoView({ block: 'nearest' })
  if (updateRoute) await router.push({ name: 'films', query: { film: String(film.id) } })
}

async function handleUpdateFilm() {
  if (!selectedFilm.value) return

  isBusy.value = true
  visibleError.value = ''
  try {
    const id = selectedFilm.value.id
    const created = await invoke<number>(id ? 'update_film_stock' : 'add_film_stock', {
      id: selectedFilm.value.id,
      brand: selectedFilm.value.brand,
      name: selectedFilm.value.name,
      iso: Number(selectedFilm.value.iso),
      filmType: selectedFilm.value.type,
      targetStatus: selectedFilm.value.targetStatus || 'unshot',
      note: selectedFilm.value.note || null
    })
    isEditing.value = false
    editSnapshot.value = null
    await fetchData()
    if (!id) {
      resetFilters()
      const item = films.value.find(film => film.id === created)
      if (item) await viewFilmDetail(item)
    }
  } catch (err) {
    console.error('Failed to update film:', err)
    visibleError.value = formatError(err, '更新胶片型号失败')
  } finally {
    isBusy.value = false
  }
}

async function handleDeleteFilm() {
  if (!selectedFilm.value) return
  const relatedCount = relatedRolls.value.length
  const message = relatedCount > 0
    ? `确定删除 ${displayName(selectedFilm.value)}，并级联删除关联的 ${relatedCount} 个拍摄卷及照片记录吗？正式图库文件仍会保留。`
    : `确定删除 ${displayName(selectedFilm.value)} 吗？`
  if (!confirm(message)) return

  isBusy.value = true
  visibleError.value = ''
  try {
    await invoke('delete_film_stock', { id: selectedFilm.value.id })
    await backToGrid()
    await fetchData()
  } catch (err) {
    console.error('Failed to delete film stock:', err)
    visibleError.value = formatError(err, '删除胶片型号失败')
  } finally {
    isBusy.value = false
  }
}

function startEditing() {
  if (!selectedFilm.value) return
  editSnapshot.value = { ...selectedFilm.value }
  isEditing.value = true
}

function cancelEditing() {
  if (!selectedFilm.value?.id) return void backToGrid()
  if (editSnapshot.value) selectedFilm.value = { ...editSnapshot.value }
  editSnapshot.value = null
  isEditing.value = false
}

async function backToGrid(updateRoute = true) {
  currentView.value = 'grid'
  selectedFilm.value = null
  relatedRolls.value = []
  isEditing.value = false
  if (updateRoute && route.query.film) await router.replace({ name: 'films' })
}

watch(() => route.query.film, value => {
  const id = Number(value)
  if (Number.isInteger(id) && id > 0 && selectedFilm.value?.id !== id) {
    const film = films.value.find(item => item.id === id)
    if (film) void viewFilmDetail(film, false)
  } else if (!value && currentView.value === 'detail') {
    void backToGrid(false)
  }
})

onMounted(async () => {
  await fetchData()
  const id = Number(route.query.film)
  const film = films.value.find(item => item.id === id)
  if (film) await viewFilmDetail(film, false)
})
</script>

<template>
  <section class="catalog" :class="{ inspecting: selectedFilm }">
    <div class="desk" :inert="isEditing || isBusy">
      <header class="row wrap">
        <h1>胶卷型号</h1><small class="grow">{{ filteredFilms.length }} / {{ films.length }}</small>
        <input v-model="search" type="search" placeholder="搜索品牌、型号" aria-label="搜索品牌、型号"/>
        <button class="secondary-btn" @click="sortByCount = !sortByCount">{{ sortByCount ? '卷数优先 ↓' : '型号 A–Z' }}</button>
        <button class="primary-btn" @click="createFilm">＋ 新增型号</button>
      </header>
      <div class="filter-panel">
          <CascadingFilter v-model:model-group="draftBrand" :options="brandFilterOptions" label="胶卷品牌筛选" all-label="全部品牌" single />
          <CascadingFilter v-model:model-group="draftType" :options="typeFilterOptions" label="胶卷类型筛选" all-label="全部类型" single />
          <CascadingFilter v-model:model-group="draftShotStatus" :options="shotStatusFilterOptions" label="拍摄状态筛选" all-label="全部拍摄状态" align-end single />
          <button class="primary-btn" @click="applyFilters">确定</button>
          <button class="secondary-btn" @click="resetFilters">重置</button>

      </div>
      <div v-if="visibleError && !selectedFilm" class="feedback-error">{{ visibleError }}</div>
      <div v-if="isLoading" class="muted">正在读取…</div>
      <div v-else-if="!filteredFilms.length" class="empty-state">没有匹配的型号</div>
      <div class="stocks">
        <button v-for="film in filteredFilms" :key="film.id" class="stock" :aria-current="film.id === selectedFilm?.id" @click="viewFilmDetail(film)">
          <FilmArtwork :brand="film.brand" :name="film.name"/>
          <strong>{{ displayName(film) }}</strong>
          <small class="row">ISO {{ film.iso }} · {{ compactFilmTypeLabel(film.type) }}<span class="grow"></span>
            <span :class="{accent: isFilmShot(film.id)}">{{ counts.get(film.id) ? counts.get(film.id) + ' 卷' : '未拍摄' }}</span>
          </small>
        </button>
      </div>
    </div>
    <aside v-if="selectedFilm" :key="selectedFilm.id" class="desk">
      <div v-if="visibleError" class="feedback-error">{{ visibleError }}</div>
      <div class="row">
        <h2 class="grow">{{ selectedFilm.id ? '型号资料' : '新增型号' }}</h2>
        <button v-if="!isEditing" class="secondary-btn" @click="startEditing">编辑</button>
        <button v-if="!isEditing" class="danger-btn" :disabled="isBusy" @click="handleDeleteFilm">删除</button>
        <button v-if="!isEditing" aria-label="关闭资料" @click="backToGrid()">✕</button>
      </div>
      <FilmArtwork class="detail-art" :brand="selectedFilm.brand" :name="selectedFilm.name"/>
        <div v-if="!isEditing" class="detail-panel">
          <h2>{{ displayName(selectedFilm) }}</h2>
          <div class="detail-grid">
            <span>ISO</span><strong>{{ selectedFilm.iso }}</strong>
            <span>类型</span><strong>{{ selectedFilm.type }}</strong>
            <span>拍摄状态</span><strong>{{ isFilmShot(selectedFilm.id) ? '已拍摄' : '未拍摄' }}</strong>
            <span>手动状态</span><strong>{{ filmTargetStatusLabel(selectedFilm.targetStatus) }}</strong>
            <span>备注</span><strong>{{ selectedFilm.note || '暂无备注' }}</strong>
          </div>
        </div>

        <div v-else class="form-panel detail-panel">
          <label>
            <span>品牌</span>
            <input v-model="selectedFilm.brand" />
          </label>
          <label>
            <span>名称</span>
            <input v-model="selectedFilm.name" />
          </label>
          <label>
            <span>ISO</span>
            <input v-model.number="selectedFilm.iso" type="number" min="1" step="1" />
          </label>
          <label>
            <span>类型</span>
            <select v-model="selectedFilm.type">
              <option v-for="type in filmTypes" :key="type" :value="type">{{ type }}</option>
            </select>
          </label>
          <label>
            <span>手动状态</span>
            <select v-model="selectedFilm.targetStatus">
              <option v-for="status in targetStatuses" :key="status" :value="status">
                {{ filmTargetStatusLabel(status) }}
              </option>
            </select>
          </label>
          <label class="full-width">
            <span>备注</span>
            <textarea v-model="selectedFilm.note"></textarea>
          </label>
          <div class="form-actions full-width">
            <button class="primary-btn" :disabled="isBusy" @click="handleUpdateFilm">保存</button>
            <button class="secondary-btn" @click="cancelEditing">取消</button>
          </div>
        </div>

      <section v-if="!isEditing">
        <h3>关联拍摄卷　{{ relatedRolls.length }}</h3>
        <button v-for="roll in relatedRolls" :key="roll.id" class="entry" @click="emit('jump-to-roll', roll.id)">
          <RollCover :roll-id="roll.id" :has-cover="!!roll.coverPath" :alt="roll.cameraInfo" />
          <div class="grow">
            <strong class="ellipsis"><span class="number">{{ String(roll.index).padStart(3, '0') }}</span> {{ roll.cameraInfo }}</strong>
            <small class="ellipsis">{{ roll.shotMonth || '未记录月份' }} · {{ roll.city || '未记录地点' }}</small>
          </div>
        </button>
      </section>
    </aside>
  </section>
</template>
<style scoped>
.detail-art { display: none; }
.catalog { display: flex; min-height: 0; flex: 1; }
.catalog > div { flex: 1; }
.filter-panel { margin: 20px 0; }
.filter-panel > div { flex-basis: 124px; }
aside { width: clamp(340px, 30vw, 480px); border-left: 1px solid var(--app-border); background: var(--app-surface); }
aside h2 { overflow-wrap: anywhere; }
aside .detail-grid { grid-template-columns: 75px 1fr; }
#app aside .detail-panel { padding: 18px 0; }
.stocks { display: grid; grid-template-columns: repeat(auto-fill,minmax(218px,1fr)); gap: 22px 16px; }
.stock { text-align: left; white-space: normal; overflow-wrap: anywhere; align-self: start; min-width: 0; }
.stock .artwork { height: clamp(134px,12vw,192px); }
.stock strong { display: block; margin: 9px 0 4px; font-size: 16px; }
.stock[aria-current=true] .artwork { outline: 2px solid var(--accent); }
h3 { margin: 16px 0; }
@media(max-width:959px) {
  .inspecting > div { display: none; }
  aside { width: 100%; }
  .detail-art { display: grid; height: 145px; margin-top: 14px; }
}
</style>
