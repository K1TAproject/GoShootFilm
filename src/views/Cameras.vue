<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { invoke } from '@tauri-apps/api/core'
import { onBeforeRouteLeave, onBeforeRouteUpdate, useRoute, useRouter } from 'vue-router'
import PageHeader from '../components/PageHeader.vue'
import EquipmentItems from '../components/EquipmentItems.vue'
import RollCover from '../components/RollCover.vue'
import DigitalAlbumCover from '../components/DigitalAlbumCover.vue'
import type { Camera, CameraDetail, CameraRoll, DigitalAlbum, EquipmentItem, RollSummary } from '../types'
import { errorMessage as formatError } from '../utils/errors'
import { filmDisplayName } from '../utils/films'

const cameras = ref<Camera[]>([])
const route = useRoute()
const router = useRouter()
const allRolls = ref<RollSummary[]>([])
const equipmentItems = ref<EquipmentItem[]>([])
const digitalAlbums = ref<DigitalAlbum[]>([])
const activeCategory = ref<'all' | 'camera' | 'lens' | 'other'>('all')
const categoryOptions = [
  { value: 'all', label: '全部' },
  { value: 'camera', label: '机身' },
  { value: 'lens', label: '镜头' },
  { value: 'other', label: '其他' },
] as const
const currentView = ref<'grid' | 'add' | 'detail' | 'item'>('grid')
const selectedItem = ref<EquipmentItem | null>(null)
const addingItem = ref<EquipmentItem['category'] | null>(null)
const addMenu = ref<HTMLDetailsElement>()

const formBrand = ref('')
const formModel = ref('')
const formCameraType = ref<'film' | 'digital'>('film')
const formFormat = ref('135')
const formSensorFormat = ref('')
const formPurchaseDate = ref('')
const formNote = ref('')

const selectedCamera = ref<Camera | null>(null)
const editSnapshot = ref<Camera | null>(null)
const relatedRolls = ref<CameraRoll[]>([])
const isEditing = ref(false)
const isLoading = ref(false)
const isBusy = ref(false)
const visibleError = ref('')
const today = (() => {
  const now = new Date()
  const year = now.getFullYear()
  const month = String(now.getMonth() + 1).padStart(2, '0')
  const day = String(now.getDate()).padStart(2, '0')
  return `${year}-${month}-${day}`
})()

const emit = defineEmits<{
  (e: 'jump-to-roll', rollId: number): void
  (e: 'jump-to-album', albumId: number): void
}>()

async function fetchCameras() {
  isLoading.value = true
  visibleError.value = ''
  try {
    const [cameraData, rollData, equipmentData, albumData] = await Promise.all([
      invoke<Camera[]>('get_cameras'),
      invoke<RollSummary[]>('get_rolls'),
      invoke<EquipmentItem[]>('get_equipment_items'),
      invoke<DigitalAlbum[]>('get_digital_albums')
    ])
    cameras.value = cameraData
    allRolls.value = rollData
    equipmentItems.value = equipmentData
    digitalAlbums.value = albumData

    if (selectedCamera.value) {
      const updated = cameras.value.find(camera => camera.id === selectedCamera.value?.id)
      if (updated) {
        selectedCamera.value = { ...updated }
      }
    }
  } catch (err) {
    console.error('Failed to fetch cameras:', err)
    visibleError.value = formatError(err, '无法读取相机数据')
  } finally {
    isLoading.value = false
  }
}

const rollCounts = computed(() => {
  const counts = new Map<number, number>()
  for (const roll of allRolls.value) counts.set(roll.cameraId, (counts.get(roll.cameraId) ?? 0) + 1)
  return counts
})

function rollCount(cameraId: number) {
  return rollCounts.value.get(cameraId) ?? 0
}

const sortedCameras = computed(() => {
  return [...cameras.value].sort((a, b) =>
    rollCount(b.id) - rollCount(a.id)
    || a.brand.localeCompare(b.brand)
    || a.model.localeCompare(b.model)
    || a.id - b.id
  )
})

const equipmentCount = computed(() => cameras.value.length + equipmentItems.value.length)
const showCameras = computed(() => activeCategory.value === 'all' || activeCategory.value === 'camera')
const visibleItems = computed(() => equipmentItems.value.filter(item =>
  activeCategory.value === 'all' || item.category === activeCategory.value
))
const categoryCount = computed(() => (showCameras.value ? cameras.value.length : 0) + visibleItems.value.length)
const cameraAlbums = computed(() => selectedCamera.value
  ? digitalAlbums.value.filter(album => album.cameraId === selectedCamera.value?.id)
  : [])
const albumCounts = computed(() => {
  const counts = new Map<number, number>()
  for (const album of digitalAlbums.value) {
    if (album.cameraId) counts.set(album.cameraId, (counts.get(album.cameraId) ?? 0) + 1)
  }
  return counts
})

function resetCameraForm() {
  formBrand.value = ''
  formModel.value = ''
  formCameraType.value = 'film'
  formFormat.value = '135'
  formSensorFormat.value = ''
  formPurchaseDate.value = ''
  formNote.value = ''
}

function openAddForm() {
  ++request
  isLoading.value = false
  resetCameraForm()
  currentView.value = 'add'
}

async function handleAddCamera() {
  if (!formBrand.value.trim() || !formModel.value.trim()) {
    visibleError.value = '请填写相机品牌和型号'
    return
  }
  if (formCameraType.value === 'digital' && !formSensorFormat.value.trim()) {
    visibleError.value = '请填写数码相机的 CMOS 规格'
    return
  }

  isBusy.value = true
  visibleError.value = ''
  try {
    await invoke('add_camera', {
      brand: formBrand.value,
      model: formModel.value,
      cameraType: formCameraType.value,
      format: formCameraType.value === 'film' ? (formFormat.value || '135') : null,
      sensorFormat: formCameraType.value === 'digital' ? formSensorFormat.value : null,
      purchaseDate: formPurchaseDate.value || null,
      note: formNote.value || null
    })
    resetCameraForm()
    await backToGrid()
    await fetchCameras()
  } catch (err) {
    console.error('Failed to add camera:', err)
    visibleError.value = formatError(err, '新增相机失败')
  } finally {
    isBusy.value = false
  }
}

let request = 0
function canLeaveForm() {
  return !(isEditing.value || addingItem.value || currentView.value === 'add') || confirm('放弃未保存的编辑并离开？')
}
onBeforeRouteLeave(() => !isBusy.value && canLeaveForm())
onBeforeRouteUpdate(canLeaveForm)

async function viewDetail(camera: Camera, updateRoute = true) {
  isLoading.value = true
  visibleError.value = ''
  const current = ++request
  try {
    const res = await invoke<CameraDetail>('get_camera_detail', { id: camera.id })
    if (current !== request) return
    selectedItem.value = null
    selectedCamera.value = res.camera
    relatedRolls.value = res.rolls || []
    isEditing.value = false
    currentView.value = 'detail'
    if (updateRoute) await router.push({ name: 'cameras', query: { camera: String(camera.id) } })
  } catch (err) {
    if (current !== request) return
    console.error('Failed to fetch camera detail:', err)
    visibleError.value = formatError(err, '读取相机详情失败')
  } finally {
    if (current === request) isLoading.value = false
  }
}

async function handleUpdateCamera() {
  if (!selectedCamera.value) return

  isBusy.value = true
  visibleError.value = ''
  try {
    await invoke('update_camera', {
      id: selectedCamera.value.id,
      brand: selectedCamera.value.brand,
      model: selectedCamera.value.model,
      status: selectedCamera.value.status,
      cameraType: selectedCamera.value.cameraType,
      format: selectedCamera.value.cameraType === 'film' ? (selectedCamera.value.format || '135') : null,
      sensorFormat: selectedCamera.value.cameraType === 'digital' ? selectedCamera.value.sensorFormat : null,
      purchaseDate: selectedCamera.value.purchaseDate || null,
      note: selectedCamera.value.note || null
    })
    isEditing.value = false
    editSnapshot.value = null
    await fetchCameras()
  } catch (err) {
    console.error('Failed to update camera:', err)
    visibleError.value = formatError(err, '更新相机失败')
  } finally {
    isBusy.value = false
  }
}

function startEditing() {
  if (!selectedCamera.value) return
  editSnapshot.value = { ...selectedCamera.value }
  isEditing.value = true
}

function cancelEditing() {
  if (editSnapshot.value) selectedCamera.value = { ...editSnapshot.value }
  editSnapshot.value = null
  isEditing.value = false
}

async function handleDeleteCamera(id: number) {
  if (!confirm('确定要删除这台相机吗？相关拍摄卷和照片记录也会被删除，但正式图库文件会保留。')) return

  isBusy.value = true
  visibleError.value = ''
  try {
    await invoke('delete_camera', { id })
    await backToGrid()
    await fetchCameras()
  } catch (err) {
    console.error('Failed to delete camera:', err)
    visibleError.value = formatError(err, '删除相机失败')
  } finally {
    isBusy.value = false
  }
}

async function backToGrid(updateRoute = true) {
  ++request
  isLoading.value = false
  currentView.value = 'grid'
  selectedCamera.value = null
  addingItem.value = null
  selectedItem.value = null
  relatedRolls.value = []
  isEditing.value = false
  if (updateRoute) await router.replace({ name: 'cameras' })
}

function viewItem(item: EquipmentItem) {
  ++request
  visibleError.value = ''
  isLoading.value = false
  selectedCamera.value = null
  selectedItem.value = item
  currentView.value = 'item'
  if (route.query.camera) void router.replace({ name: 'cameras' })
}

async function chooseCategory(category: typeof activeCategory.value) {
  if (addMenu.value) addMenu.value.open = false
  activeCategory.value = category
  if (showCameras.value && selectedCamera.value && currentView.value === 'detail') return
  if (selectedItem.value && visibleItems.value.includes(selectedItem.value)) return
  await backToGrid()
  if (window.innerWidth < 960 || activeCategory.value !== category) return
  if (showCameras.value && sortedCameras.value.length) await viewDetail(sortedCameras.value[0])
  else if (visibleItems.value.length) viewItem(visibleItems.value[0])
}

function startAdd(category: 'camera' | EquipmentItem['category']) {
  if (addMenu.value) addMenu.value.open = false
  visibleError.value = ''
  if (category === 'camera') openAddForm()
  else {
    ++request
    isLoading.value = false
    addingItem.value = category
  }
}

async function refreshItems(id?: number) {
  await fetchCameras()
  addingItem.value = null
  const item = equipmentItems.value.find(row => row.id === id)
  if (item) viewItem(item)
  else if (window.innerWidth >= 960 && visibleItems.value.length) viewItem(visibleItems.value[0])
  else await backToGrid()
}

watch(() => route.query.camera, value => {
  const id = Number(value)
  if (Number.isInteger(id) && id > 0 && selectedCamera.value?.id !== id) {
    const camera = cameras.value.find(item => item.id === id)
    if (camera) {
      activeCategory.value = 'camera'
      void viewDetail(camera, false)
    }
  } else if (!value && currentView.value === 'detail') {
    void backToGrid(false)
  }
})

onMounted(async () => {
  await fetchCameras()
  const id = Number(route.query.camera)
  const camera = cameras.value.find(item => item.id === id)
  if (camera) await viewDetail(camera, false)
  else if (window.innerWidth >= 960) await chooseCategory('all')
})
</script>

<template>
  <section class="workspace" :class="{ listing: currentView === 'grid' && !addingItem }">
    <aside class="rail" :inert="isBusy || isEditing || !!addingItem || currentView === 'add'">
      <div class="rail-head">
        <header class="row">
          <h1>器材</h1><small class="grow">{{ categoryCount }}<template v-if="activeCategory !== 'all'"> / {{ equipmentCount }}</template></small>
          <details v-if="activeCategory === 'all'" ref="addMenu" class="add-menu"
            @focusout="!($event.currentTarget as Element).contains($event.relatedTarget as Node) && addMenu && (addMenu.open = false)"
            @keydown.esc="addMenu && (addMenu.open = false)">
            <summary class="primary-btn">＋ 添加　⌄</summary>
            <div>
              <button @click="startAdd('camera')">添加机身</button>
              <button @click="startAdd('lens')">添加镜头</button>
              <button @click="startAdd('other')">添加其他器材</button>
            </div>
          </details>
          <button v-else class="primary-btn" @click="startAdd(activeCategory)">
            ＋ 添加{{ activeCategory === 'camera' ? '机身' : activeCategory === 'lens' ? '镜头' : '其他器材' }}
          </button>
        </header>
        <div class="toolbar">
          <button v-for="option in categoryOptions" :key="option.value" :aria-pressed="activeCategory === option.value"
            :class="{ active: activeCategory === option.value }" @click="chooseCategory(option.value)">{{ option.label }}</button>
        </div>
      </div>
      <div :key="activeCategory" class="rail-body">
        <template v-if="showCameras">
          <button v-for="camera in sortedCameras" :key="camera.id" class="entry" :aria-current="camera.id === selectedCamera?.id" @click="viewDetail(camera)">
            <div class="grow">
              <strong class="ellipsis">{{ camera.brand }} {{ camera.model }}</strong>
              <small>{{ camera.cameraType === 'digital' ? '数码机身 · ' + (albumCounts.get(camera.id) || 0) + ' 册' : '胶片机身 · ' + rollCount(camera.id) + ' 卷' }}</small>
            </div>
            <small>{{ camera.status === 'active' ? '在用' : '闲置' }}</small>
          </button>
        </template>
        <button v-for="item in visibleItems" :key="item.category + item.id" class="entry" :aria-current="item.id === selectedItem?.id" @click="viewItem(item)">
          <div class="grow">
            <strong class="ellipsis">{{ item.brand }} {{ item.model }}</strong>
            <small class="ellipsis">{{ item.category === 'lens' ? '镜头 · ' + (item.mount || '未记录卡口') : item.subtype || '其他器材' }}</small>
          </div>
          <small>{{ item.status === 'active' ? '在用' : '闲置' }}</small>
        </button>
        <div v-if="!categoryCount && !isLoading" class="empty-state">暂无器材</div>
        <div v-if="visibleError && currentView === 'grid'" class="compact feedback-error">{{ visibleError }}</div>
      </div>
    </aside>
    <div class="desk" :key="activeCategory + currentView + (selectedCamera?.id || selectedItem?.id)">
      <div v-if="visibleError" class="feedback-error" role="alert">{{ visibleError }}</div>
      <div v-if="isLoading" class="muted">读取中…</div>
      <button v-if="currentView !== 'add' && !isEditing && !addingItem" class="compact secondary-btn" @click="backToGrid()">☰ 器材</button>
      <EquipmentItems v-if="addingItem || (currentView === 'item' && selectedItem)" :key="addingItem || selectedItem?.id"
        v-model:editing="isEditing" v-model:busy="isBusy" :viewing="addingItem ? null : selectedItem" :adding="addingItem"
        @refresh="refreshItems" @cancel="addingItem = null"/>
    <div v-else-if="currentView === 'add'" class="stack">
      <PageHeader title="新增相机机身" show-back @back="backToGrid()" />

      <div class="form-panel">
        <label>
          <span>相机类型</span>
          <select v-model="formCameraType"><option value="film">胶片相机</option><option value="digital">数码相机</option></select>
        </label>
        <label>
          <span>品牌 *</span>
          <input v-model="formBrand" placeholder="Nikon" />
        </label>
        <label>
          <span>型号 *</span>
          <input v-model="formModel" placeholder="F2" />
        </label>
        <label v-if="formCameraType === 'film'">
          <span>胶片画幅</span>
          <input v-model="formFormat" placeholder="135" />
        </label>
        <label v-else>
          <span>CMOS 规格 *</span>
          <input v-model="formSensorFormat" placeholder="APS-C / 全画幅 / 中画幅" />
        </label>
        <label>
          <span>购入日期</span>
          <input v-model="formPurchaseDate" type="date" :max="today" />
        </label>
        <label class="full-width">
          <span>备注</span>
          <textarea v-model="formNote"></textarea>
        </label>
        <div class="form-actions full-width">
          <button class="primary-btn" :disabled="isBusy" @click="handleAddCamera">保存</button>
          <button class="secondary-btn" @click="backToGrid()">取消</button>
        </div>
      </div>
    </div>

    <div v-else-if="currentView === 'detail' && selectedCamera" class="stack">

      <header class="row wrap">
        <h1 class="grow">{{ selectedCamera.brand }} {{ selectedCamera.model }}</h1>
        <template v-if="!isEditing">
          <button class="secondary-btn" @click="startEditing">编辑</button>
          <button class="danger-btn" :disabled="isBusy" @click="handleDeleteCamera(selectedCamera.id)">删除</button>
          <RouterLink class="primary-btn" :to="{name: selectedCamera.cameraType === 'film' ? 'rolls' : 'albums', query: {new: selectedCamera.id}}">
            ＋ {{ selectedCamera.cameraType === 'film' ? '新建卷' : '新建相册' }}
          </RouterLink>
        </template>
      </header>
      <div v-if="!isEditing" class="detail-panel">
        <div class="detail-grid">
          <span>状态</span><strong>{{ selectedCamera.status === 'active' ? '在用' : '闲置' }}</strong>
          <span>相机类型</span><strong>{{ selectedCamera.cameraType === 'digital' ? '数码相机' : '胶片相机' }}</strong>
          <span>{{ selectedCamera.cameraType === 'digital' ? 'CMOS 规格' : '胶片画幅' }}</span><strong>{{ selectedCamera.cameraType === 'digital' ? selectedCamera.sensorFormat : (selectedCamera.format || '135') }}</strong>
          <span>购入日期</span><strong>{{ selectedCamera.purchaseDate || '未记录' }}</strong>
          <span>{{ selectedCamera.cameraType === 'digital' ? '已归档相册' : '已拍摄卷数' }}</span><strong>{{ selectedCamera.cameraType === 'digital' ? cameraAlbums.length : relatedRolls.length }}</strong>
          <span>备注</span><strong>{{ selectedCamera.note || '暂无备注' }}</strong>
        </div>
      </div>

      <div v-else class="form-panel">
        <label>
          <span>相机类型</span>
          <select v-model="selectedCamera.cameraType"><option value="film">胶片相机</option><option value="digital">数码相机</option></select>
        </label>
        <label>
          <span>品牌</span>
          <input v-model="selectedCamera.brand" />
        </label>
        <label>
          <span>型号</span>
          <input v-model="selectedCamera.model" />
        </label>
        <label>
          <span>状态</span>
          <select v-model="selectedCamera.status">
            <option value="active">在用</option>
            <option value="inactive">闲置</option>
          </select>
        </label>
        <label v-if="selectedCamera.cameraType === 'film'">
          <span>胶片画幅</span>
          <input v-model="selectedCamera.format" />
        </label>
        <label v-else>
          <span>CMOS 规格</span>
          <input v-model="selectedCamera.sensorFormat" />
        </label>
        <label>
          <span>购入日期</span>
          <input v-model="selectedCamera.purchaseDate" type="date" :max="today" />
        </label>
        <label class="full-width">
          <span>备注</span>
          <textarea v-model="selectedCamera.note"></textarea>
        </label>
        <div class="form-actions full-width">
          <button class="primary-btn" :disabled="isBusy" @click="handleUpdateCamera">保存</button>
          <button class="secondary-btn" @click="cancelEditing">取消</button>
        </div>
      </div>


      <template v-if="!isEditing">
        <h2>{{ selectedCamera.cameraType === 'film' ? '关联拍摄卷' : '关联数码相册' }}</h2>
        <div v-if="selectedCamera.cameraType === 'film'" class="related">
          <small v-if="!relatedRolls.length">暂无拍摄记录</small>
          <button v-for="roll in relatedRolls" :key="roll.id" @click="emit('jump-to-roll', roll.id)">
            <RollCover :roll-id="roll.id" :has-cover="!!allRolls.find(r => r.id === roll.id)?.coverPath" :alt="roll.city || roll.filmName" />
            <strong><span class="number">{{ String(roll.rollIndex).padStart(3, '0') }}</span> {{ filmDisplayName(roll.filmBrand, roll.filmName) }}</strong>
            <small>{{ roll.shotMonth || '未记录月份' }} · {{ roll.city || '未记录地点' }}</small>
          </button>
        </div>
        <div v-else class="related">
          <small v-if="!cameraAlbums.length">暂无数码相册</small>
          <button v-for="album in cameraAlbums" :key="album.id" @click="emit('jump-to-album', album.id)">
            <DigitalAlbumCover :photo-id="album.coverPhotoId" :version="album.coverVersion" />
            <strong>{{ album.title }}</strong>
            <small>{{ album.shotDate || '未记录日期' }} · {{ album.photoCount }} 张照片</small>
          </button>
        </div>
      </template>
    </div>
    <div v-else class="empty-state">选择或添加器材</div>
    </div>
  </section>
</template>
<style scoped>
.toolbar { margin-top: 18px; gap: 9px; justify-content: space-between; }
.add-menu { position: relative; }
.add-menu summary { list-style: none; }
.add-menu div {
  z-index: 4;
  position: absolute;
  top: calc(100% + 4px);
  right: 0;
  display: grid;
  min-width: 140px;
  padding: 5px;
  border: 1px solid var(--app-border-strong);
  border-radius: 6px;
  background: var(--app-surface);
}
.add-menu button { padding: 9px 12px; text-align: left; }
.entry strong { margin-bottom: 4px; }
.desk h1 { overflow-wrap: anywhere; }
.detail-grid { grid-template-columns: auto 1fr auto 1fr; margin: 0; }
.related { display: grid; grid-template-columns: repeat(auto-fill,minmax(210px,1fr)); gap: 18px; }
.related button { text-align: left; white-space: normal; overflow-wrap: anywhere; }
.related strong { display: block; margin: 8px 0 4px; font-size: 16px; }
.related .cover, .related .roll-cover { height: 144px; border-radius: 3px; }
</style>
