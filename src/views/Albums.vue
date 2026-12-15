<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { invoke } from '@tauri-apps/api/core'
import { open } from '@tauri-apps/plugin-dialog'
import { onBeforeRouteLeave, onBeforeRouteUpdate, useRoute, useRouter } from 'vue-router'
import CascadingFilter from '../components/CascadingFilter.vue'
import DigitalAlbumCover from '../components/DigitalAlbumCover.vue'
import PageHeader from '../components/PageHeader.vue'
import PhotoGallery from '../components/PhotoGallery.vue'
import CollectionWorkspace from '../components/CollectionWorkspace.vue'
import CollectionActions from '../components/CollectionActions.vue'
import Glyph from '../components/Glyph.vue'

import type {
  Camera,
  DigitalAlbum,
  DigitalAlbumDetail,
  DigitalImportAnalysisItem,
  ImportResult,
  LabPreview,
  LabPreviewState,
  LibraryStatus,
  Photo,
  PhotoVersion,
} from '../types'
import { errorMessage } from '../utils/errors'

const route = useRoute()
const router = useRouter()
const descending = ref(true)
let requestId = 0
function canLeaveForm() {
  return !(view.value === 'form') || confirm('放弃未保存的编辑并离开？')
}
onBeforeRouteLeave(() => !(busy.value) && canLeaveForm())
onBeforeRouteUpdate(canLeaveForm)

function restoreSelection() {
  const saved = Number(localStorage.getItem('studio.album'))
  const item = filteredAlbums.value.find(row => row.id === saved) || filteredAlbums.value[0]
  if (item) void openDetail(item.id, false)
}

const albums = ref<DigitalAlbum[]>([])
const cameras = ref<Camera[]>([])
const selected = ref<DigitalAlbumDetail | null>(null)
const view = ref<'grid' | 'form' | 'detail'>('grid')
const editing = ref(false)
const loading = ref(false)
const busy = ref(false)
const error = ref('')
const info = ref('')
const libraryAvailable = ref(false)
const shotDate = ref('')
const cameraId = ref<number | null>(null)
const city = ref('')
const note = ref('')
const activeVersion = ref<PhotoVersion>('edit')
const previews = ref<Record<string, LabPreviewState>>({})
const imageErrors = ref<Record<string, string>>({})
const importOpen = ref(false)
const importVersion = ref<'raw' | 'edit'>('edit')
const importItems = ref<DigitalImportAnalysisItem[]>([])
const importError = ref('')
const draftCameraFilter = ref('')
const draftYearFilter = ref('')
const draftMonthFilter = ref('')
const activeCameraFilter = ref('')
const activeYearFilter = ref('')
const activeMonthFilter = ref('')

const photoAdapters = computed<Photo[]>(() => (selected.value?.photos || []).map(photo => ({
  id: photo.id,
  displayName: photo.pairingKey,
  labScanPath: photo.rawPath,
  editScanPath: photo.editPath,
  isFavorite: photo.isFavorite,
})))
const albumCameraOptions = computed(() => cameras.value.filter(camera =>
  camera.cameraType === 'digital' || camera.id === cameraId.value
))
const duplicatePairingKeys = computed(() => {
  const counts = new Map<string, number>()
  for (const item of importItems.value) {
    const key = item.pairingKey.trim().toLocaleLowerCase()
    if (key) counts.set(key, (counts.get(key) || 0) + 1)
  }
  return new Set([...counts].filter(([, count]) => count > 1).map(([key]) => key))
})
const filterCameras = computed(() => cameras.value.filter(camera =>
  albums.value.some(album => album.cameraId === camera.id)
))
const availableYears = computed(() => Array.from(new Set(
  albums.value
    .map(album => album.shotDate?.match(/^(\d{4})-(\d{2})$/)?.[1])
    .filter((year): year is string => Boolean(year))
)).sort((a, b) => b.localeCompare(a)))
const availableMonths = computed(() => Array.from(new Set(
  albums.value
    .map(album => album.shotDate?.match(/^(\d{4})-(\d{2})$/))
    .filter(match => match?.[1] === draftYearFilter.value)
    .map(match => match![2])
)).sort())
const cameraFilterOptions = computed(() => filterCameras.value.map(camera => ({
  value: String(camera.id),
  label: `${camera.brand} ${camera.model}`,
  items: [],
})))
const dateFilterOptions = computed(() => availableYears.value.map(year => ({
  value: year,
  label: `${year} 年`,
  items: Array.from(new Set(
    albums.value
      .map(album => album.shotDate?.match(/^(\d{4})-(\d{2})$/))
      .filter(match => match?.[1] === year)
      .map(match => match![2])
  )).sort().map(month => ({ value: month, label: `${Number(month)} 月` })),
})))
const filteredAlbums = computed(() => albums.value.filter(album => {
  const matchesCamera = activeCameraFilter.value ? String(album.cameraId) === activeCameraFilter.value : true
  const matchesYear = activeYearFilter.value ? album.shotDate?.startsWith(`${activeYearFilter.value}-`) : true
  const matchesMonth = activeYearFilter.value && activeMonthFilter.value
    ? album.shotDate === `${activeYearFilter.value}-${activeMonthFilter.value}`
    : true
  return matchesCamera && matchesYear && matchesMonth
}).sort((a, b) => (descending.value ? -1 : 1) * (a.shotDate || '').localeCompare(b.shotDate || '')))

function applyFilters() {
  activeCameraFilter.value = draftCameraFilter.value
  activeYearFilter.value = draftYearFilter.value
  activeMonthFilter.value = draftMonthFilter.value
  if (!filteredAlbums.value.some(row => row.id === selected.value?.id)) {
    if (filteredAlbums.value.length) void openDetail(filteredAlbums.value[0].id)
    else void backToGrid()
  }
}

function resetFilters() {
  draftCameraFilter.value = ''
  draftYearFilter.value = ''
  draftMonthFilter.value = ''
  activeCameraFilter.value = ''
  activeYearFilter.value = ''
  activeMonthFilter.value = ''
  if (!selected.value) restoreSelection()
}

function resetForm() {
  shotDate.value = ''
  cameraId.value = null
  city.value = ''
  note.value = ''
}

async function fetchAlbums() {
  loading.value = true
  error.value = ''
  try {
    const [albumData, cameraData, library] = await Promise.all([
      invoke<DigitalAlbum[]>('get_digital_albums'),
      invoke<Camera[]>('get_cameras'),
      invoke<LibraryStatus>('get_library_status'),
    ])
    albums.value = albumData
    cameras.value = cameraData
    libraryAvailable.value = library.available
  } catch (cause) {
    error.value = errorMessage(cause, '无法读取数码相册')
  } finally {
    loading.value = false
  }
}

function openCreate() {
  requestId++
  loading.value = false
  resetForm()
  editing.value = false
  view.value = 'form'
}

async function saveAlbum() {
  busy.value = true
  error.value = ''
  try {
    const payload = {
      cameraId: cameraId.value,
      shotDate: shotDate.value || null,
      city: city.value || null,
      note: note.value || null,
    }
    const id = editing.value && selected.value
      ? (await invoke('update_digital_album', { id: selected.value.id, ...payload }), selected.value.id)
      : await invoke<number>('add_digital_album', payload)
    await fetchAlbums()
    await openDetail(id, true)
  } catch (cause) {
    error.value = errorMessage(cause, editing.value ? '更新相册失败' : '新建相册失败')
  } finally {
    busy.value = false
  }
}

async function openDetail(id: number, updateRoute = true) {
  const request = ++requestId
  loading.value = true
  error.value = ''
  try {
    const detail = await invoke<DigitalAlbumDetail>('get_digital_album_detail', { id })
    if (request !== requestId) return
    info.value = ''
    selected.value = detail
    activeVersion.value = selected.value.editCount > 0 ? 'edit' : selected.value.rawCount > 0 ? 'lab' : 'edit'
    previews.value = {}
    imageErrors.value = {}
    localStorage.setItem('studio.album', String(selected.value.id))
    view.value = 'detail'
    if (updateRoute) await router.push({ name: 'albums', query: { ...route.query, new: undefined, album: String(id) } })
  } catch (cause) {
    if (request !== requestId) return
    error.value = errorMessage(cause, '无法读取相册详情')
  } finally {
    if (request === requestId) loading.value = false
  }
}

async function backToGrid(updateRoute = true) {
  ++requestId
  loading.value = false
  selected.value = null
  view.value = 'grid'
  if (updateRoute) await router.replace({ name: 'albums' })
}

async function backFromDetail() {
  const cameraId = Number(route.query.camera)
  if (route.query.from === 'camera' && Number.isInteger(cameraId) && cameraId > 0) {
    await router.replace({ name: 'cameras', query: { camera: String(cameraId) } })
    return
  }
  await backToGrid()
}

function backFromForm() {
  if (selected.value) {
    view.value = 'detail'
    return
  }
  void backToGrid()
}

function startEdit() {
  if (!selected.value) return
  shotDate.value = selected.value.shotDate?.slice(0, 7) || ''
  cameraId.value = selected.value.cameraId || null
  city.value = selected.value.city || ''
  note.value = selected.value.note || ''
  editing.value = true
  view.value = 'form'
}

async function removeAlbum() {
  if (!selected.value || !confirm('确定删除这个相册及照片记录吗？可再生预览会清理，但正式原图和调色图文件会保留。')) return
  busy.value = true
  try {
    const position = Math.max(0, filteredAlbums.value.findIndex(row => row.id === selected.value?.id))
    await invoke('delete_digital_album', { id: selected.value.id })
    const cameraId = Number(route.query.camera)
    const hasParent = route.query.from === 'camera' && Number.isInteger(cameraId) && cameraId > 0
    if (hasParent) busy.value = false
    await backFromDetail()
    if (!hasParent) {
      await fetchAlbums()
      const next = filteredAlbums.value[Math.min(position, filteredAlbums.value.length - 1)]
      if (next) await openDetail(next.id, false)
    }
    info.value = '相册记录已删除；正式图库文件已保留。'
  } catch (cause) {
    error.value = errorMessage(cause, '删除相册失败')
  } finally {
    busy.value = false
  }
}

function key(photo: Photo, version: PhotoVersion) { return `${version}:${photo.id}` }

async function loadPreview(photo: Photo, version: PhotoVersion, thumbnail = true) {
  const previewKey = key(photo, version)
  if (thumbnail && (previews.value[previewKey]?.loading || previews.value[previewKey]?.previewPath)) return
  if (thumbnail) previews.value[previewKey] = { loading: true }
  try {
    const result = await invoke<LabPreview>('get_digital_photo_preview', {
      photoId: photo.id,
      version: version === 'lab' ? 'raw' : 'edit',
      thumbnail,
    })
    if (thumbnail) previews.value[previewKey] = { loading: false, previewPath: result.previewPath }
    return result.previewPath
  } catch (cause) {
    const message = errorMessage(cause, version === 'lab' ? '原图预览无法生成' : '调色图无法读取')
    if (thumbnail) previews.value[previewKey] = { loading: false, error: message }
    else error.value = message
  }
}

function retryPreview(photo: Photo, version: PhotoVersion) {
  delete previews.value[key(photo, version)]
  delete imageErrors.value[key(photo, version)]
  void loadPreview(photo, version)
}

async function toggleFavorite(photo: Photo) {
  let next: boolean
  try {
    next = await invoke<boolean>('toggle_digital_photo_favorite', { photoId: photo.id })
  } catch (cause) {
    error.value = errorMessage(cause, '更新收藏状态失败')
    return
  }
  const target = selected.value?.photos.find(item => item.id === photo.id)
  if (target) target.isFavorite = next
  try {
    // 相册列表的封面来源依赖标星状态，详情中切换后同步刷新列表摘要。
    albums.value = await invoke<DigitalAlbum[]>('get_digital_albums')
  } catch (cause) {
    error.value = errorMessage(cause, '收藏已更新，但相册封面刷新失败')
  }
}

async function deletePhoto(photoId: number) {
  const current = selected.value
  const photo = current?.photos.find(item => item.id === photoId)
  if (!current || !photo) return
  const label = `相册「${current.title}」 · ${photo.pairingKey}`
  if (!confirm(`确认删除照片记录？\n${label}\n原图和调色图的关联将同时移除，正式文件会保留。`)) return
  busy.value = true
  try {
    await invoke('delete_digital_photo', { photoId })
    await fetchAlbums()
    if (selected.value) await openDetail(selected.value.id, false)
    info.value = '照片记录已删除；正式文件已保留。'
  } catch (cause) {
    const message = errorMessage(cause, '删除照片记录失败')
    if (message.includes('已删除') && selected.value) {
      await fetchAlbums()
      await openDetail(selected.value.id, false)
    }
    error.value = message
  } finally {
    busy.value = false
  }
}

async function chooseImport(version: 'raw' | 'edit') {
  if (!selected.value || !libraryAvailable.value) {
    error.value = '请先在设置中选择可用的图库目录。'
    return
  }
  const owner = selected.value.id
  const result = await open({
    multiple: true,
    title: version === 'raw' ? '选择原图' : '选择调色图',
    filters: [{ name: version === 'raw' ? '原图' : '调色图', extensions: version === 'raw' ? ['cr2', 'tif', 'tiff', 'jpg', 'jpeg'] : ['png', 'jpg', 'jpeg', 'webp'] }],
  })
  const paths = !result ? [] : Array.isArray(result) ? result : [result]
  if (!paths.length || owner !== selected.value?.id) return
  try {
    const analysis = await invoke<Omit<DigitalImportAnalysisItem, 'conflictAction'>[]>('analyze_digital_import', {
      albumId: selected.value.id,
      version,
      sourcePaths: paths,
    })
    if (owner !== selected.value?.id) return
    importVersion.value = version
    importItems.value = analysis.map(item => ({ ...item, conflictAction: item.existingVersion ? 'ask' : 'add' }))
    importError.value = ''
    importOpen.value = true
  } catch (cause) {
    error.value = errorMessage(cause, '检查导入文件失败')
  }
}

async function confirmImport() {
  if (!selected.value) return
  if (importItems.value.some(item => item.conflictAction === 'cancel')) {
    importOpen.value = false
    info.value = '已取消整批导入，未写入任何数据。'
    return
  }
  const empty = importItems.value.find(item => !item.pairingKey.trim())
  if (empty) {
    importError.value = `${empty.fileName} 的配对名称不能为空。`
    return
  }
  if (duplicatePairingKeys.value.size) {
    importError.value = '本批次仍有重复配对名称，请修改后重试。'
    return
  }
  const unresolved = importItems.value.find(item => item.existingVersion && !['skip', 'replace', 'cancel'].includes(item.conflictAction))
  if (unresolved) {
    importError.value = `${unresolved.pairingKey} 已存在当前版本，请选择跳过、替换或取消。`
    return
  }
  busy.value = true
  try {
    const result = await invoke<ImportResult>('import_digital_photos', {
      albumId: selected.value.id,
      version: importVersion.value,
      entries: importItems.value.map(item => ({
        sourcePath: item.sourcePath,
        pairingKey: item.pairingKey,
        conflictAction: item.conflictAction,
      })),
    })
    importOpen.value = false
    await fetchAlbums()
    await openDetail(selected.value.id, false)
    activeVersion.value = importVersion.value === 'raw' ? 'lab' : 'edit'
    info.value = `整批导入完成：新增 ${result.importedCount}，配对或替换 ${result.updatedCount}，跳过 ${result.skippedCount}。`
  } catch (cause) {
    importError.value = errorMessage(cause, '导入失败，整批未写入')
  } finally {
    busy.value = false
  }
}

async function openDirectory() {
  if (!selected.value) return
  try {
    await invoke('get_digital_media_directory', {
      albumId: selected.value.id,
      version: activeVersion.value === 'lab' ? 'raw' : 'edit',
    })
  } catch (cause) {
    error.value = errorMessage(cause, '无法打开图片原始位置')
  }
}

async function refreshLibrary() {
  libraryAvailable.value = (await invoke<LibraryStatus>('get_library_status')).available
}

function updatePairing(item: DigitalImportAnalysisItem, key: string) {
  item.pairingKey = key
  const match = selected.value?.photos.find(p => p.pairingKey.toLowerCase() === key.trim().toLowerCase())
  item.existingVersion = Boolean(importVersion.value === 'raw' ? match?.rawPath : match?.editPath)
  item.pairedVersion = Boolean(importVersion.value === 'raw' ? match?.editPath : match?.rawPath)
  item.conflictAction = item.existingVersion ? 'ask' : 'add'
}
watch(() => route.query.album, value => {
  const id = Number(value)
  if (Number.isInteger(id) && id > 0 && selected.value?.id !== id) void openDetail(id, false)
  else if (!value && view.value === 'detail') void backToGrid(false)
})

watch(draftYearFilter, () => {
  if (!availableMonths.value.includes(draftMonthFilter.value)) draftMonthFilter.value = ''
})

onUnmounted(() => window.removeEventListener('goshootfilm:library-changed', refreshLibrary))
onMounted(async () => {
  window.addEventListener('goshootfilm:library-changed', refreshLibrary)
  await fetchAlbums()
  const id = Number(route.query.album)
  if (albums.value.some(item => item.id === id)) await openDetail(id, false)
  else if (route.query.new) {
    openCreate()
    cameraId.value = Number(route.query.new)
  } else restoreSelection()
})
</script>

<template>
  <CollectionWorkspace v-model:descending="descending" title="数码相册" create="新建相册"
    :selected="selected?.id" :listing="view === 'grid'" :total="albums.length" :count="filteredAlbums.length"
    :locked="busy || importOpen || view === 'form'" :loading="loading" :info="info" :error="error"
    @add="openCreate" @clear="error = info = ''">
    <template #filters>
        <CascadingFilter v-model:model-group="draftCameraFilter" :options="cameraFilterOptions" label="数码相机筛选" all-label="全部数码相机" single />
        <CascadingFilter
          v-model:model-group="draftYearFilter"
          v-model:model-item="draftMonthFilter"
          :options="dateFilterOptions"
          label="拍摄时间筛选"
          all-label="全部拍摄时间"
          child-all-label="全年"
          align-end
        />
        <button class="primary-btn" type="button" @click="applyFilters">确定</button>
        <button class="secondary-btn" type="button" @click="resetFilters">重置筛选</button>
    </template>
    <template #list>
      <button v-for="album in filteredAlbums" :key="album.id" class="entry" :aria-current="selected?.id === album.id" @click="openDetail(album.id)">
        <DigitalAlbumCover :photo-id="album.coverPhotoId" :version="album.coverVersion" />
        <div class="grow">
          <strong class="ellipsis" :title="album.title">{{ album.title }}</strong>
          <span class="ellipsis">{{ album.cameraModel || '未指定机身' }} · {{ album.photoCount }} 张</span>
          <small class="ellipsis">原图 {{ album.rawCount }}　调色 {{ album.editCount }}</small>
        </div>
      </button>
    </template>
    <div v-if="view === 'form'" class="stack">
      <PageHeader :title="editing ? '编辑相册' : '新建相册'" show-back @back="backFromForm" />
      <div class="form-panel">
        <label><span>拍摄月份</span><input v-model="shotDate" type="month" /></label>
        <label><span>数码相机</span><select v-model="cameraId"><option :value="null">未指定</option><option v-for="camera in albumCameraOptions" :key="camera.id" :value="camera.id">{{ camera.brand }} {{ camera.model }}</option></select></label>
        <label><span>地点</span><input v-model="city" /></label>
        <label class="wide"><span>备注</span><textarea v-model="note"></textarea></label>
        <div class="form-actions wide"><button class="primary-btn" type="button" :disabled="busy" @click="saveAlbum">{{ busy ? '保存中…' : '保存' }}</button></div>
      </div>
    </div>

    <template v-else-if="selected">
      <button v-if="route.query.from" class="secondary-btn" @click="backFromDetail">← 返回器材</button>
      <button v-else class="compact secondary-btn" @click="backToGrid()">☰ 数码相册</button>
      <div class="collection-heading row wrap">
        <div class="grow">
          <h1>{{ selected.title }}</h1>
          <div class="row wrap muted">
            <RouterLink v-if="selected.cameraId" :to="{ name: 'cameras', query: { camera: selected.cameraId } }"><Glyph name="camera"/> {{ selected.cameraBrand }} {{ selected.cameraModel }}</RouterLink>
            <span v-else>未指定机身</span>
            {{ photoAdapters.length }} 张　/　{{ photoAdapters.filter(p => p.isFavorite).length }} 张收藏
          </div>
        </div>
        <CollectionActions :busy="busy || loading" :available="libraryAvailable" :version="activeVersion" original="原图"
          @edit="startEdit" @remove="removeAlbum" @import="chooseImport($event === 'lab' ? 'raw' : 'edit')"/>
      </div>
      <details v-if="selected.note" class="note"><summary>备注</summary>{{ selected.note }}</details>
        <PhotoGallery
          :photos="photoAdapters"
          :version="activeVersion"
          :previews="previews"
          :image-errors="imageErrors"
          :busy="busy"
          lab-label="原图"
          @update:version="activeVersion = $event"
          @directory="openDirectory"
          :resolve="(photo, version) => loadPreview(photo, version, false)"
          @favorite="toggleFavorite"
          @delete="deletePhoto"
          @request-preview="loadPreview"
          @retry-preview="retryPreview"
          @image-error="(photo, version) => imageErrors[key(photo, version)] = '图片无法显示'"
        />

    </template>
    <div v-else-if="!loading" class="empty-state">{{ albums.length ? '请选择相册' : '新建相册后即可导入照片' }}</div>
    <div v-if="importOpen" class="modal" @click.self="!busy && (importOpen = false)">
      <section class="import-dialog" role="dialog" aria-modal="true">
        <header><div><h2>导入{{ importVersion === 'raw' ? '原图' : '调色图' }}</h2><p>按不含扩展名的文件名配对；可以在导入前修改配对名称。</p></div><button class="close" :disabled="busy" @click="!busy && (importOpen = false)">×</button></header>
        <div class="import-body">
          <div class="import-feedback"><div v-if="importError" class="feedback-error">{{ importError }}</div></div>
          <div class="import-list">
          <article v-for="item in importItems" :key="item.sourcePath">
            <strong>{{ item.fileName }}</strong>
            <label><span>配对名称</span><input :value="item.pairingKey" :disabled="busy" @input="updatePairing(item, ($event.target as HTMLInputElement).value)" /></label>
            <span v-if="duplicatePairingKeys.has(item.pairingKey.trim().toLocaleLowerCase())" class="issue">本批次存在重复配对名称</span>
            <select v-if="item.existingVersion" v-model="item.conflictAction">
              <option value="ask" disabled>请选择冲突处理</option><option value="skip">跳过</option><option value="replace">替换记录版本</option><option value="cancel">取消整批</option>
            </select>
            <small v-else>{{ item.pairedVersion ? '将补充到已有配对记录' : '将新增照片记录' }}</small>
          </article>
          </div>
        </div>
        <div class="form-actions import-actions"><button class="primary-btn" :disabled="busy" @click="confirmImport">{{ busy ? '导入中…' : '确认整批导入' }}</button><button class="secondary-btn" :disabled="busy" @click="importOpen = false">取消</button></div>
      </section>
    </div>
  </CollectionWorkspace>
</template>

<style scoped>
.wide { grid-column: 1 / -1; }
.modal { position: fixed; inset: 0; z-index: 10030; display: grid; place-items: center; background: rgba(2,5,9,.82); padding: 20px; }
.import-dialog { width: min(820px, 100%); max-height: 88vh; min-height: 0; display: grid; grid-template-rows: auto minmax(0, 1fr) auto; gap: 14px; overflow: hidden; border: 1px solid #303948; border-radius: 12px; background: #141920; padding: 20px; }
.import-dialog header { display: flex; justify-content: space-between; gap: 12px; }
.import-dialog h2, .import-dialog p { margin: 0; }
.import-dialog p { margin-top: 5px; color: #8f9bad; font-size: 12px; }
.close { border: 0; background: transparent; color: #e5e7eb; font-size: 24px; cursor: pointer; }
.import-body { min-height: 0; display: grid; grid-template-rows: auto minmax(0, 1fr); gap: 10px; overflow: hidden; }
.import-list { min-height: 0; max-height: calc(88vh - 190px); display: grid; align-content: start; gap: 9px; overflow-y: auto; padding-right: 4px; }
.import-list article { display: grid; grid-template-columns: minmax(120px, 1fr) minmax(180px, 1fr) auto; align-items: end; gap: 10px; border: 1px solid #29313d; border-radius: 8px; padding: 11px; }
.import-list strong { overflow-wrap: anywhere; }
.import-list small { color: #8f9bad; }
.issue { color: #f1a8ad; font-size: 12px; }
.import-actions { flex: none; }
.empty-state { border: 1px dashed #303846; border-radius: 9px; padding: 32px; color: #8f9bad; text-align: center; }
@media(max-width:720px) { .import-list article { grid-template-columns: 1fr; } }
</style>
