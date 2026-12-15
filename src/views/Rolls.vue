<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { invoke } from '@tauri-apps/api/core'
import { open } from '@tauri-apps/plugin-dialog'
import { getCurrentWebview } from '@tauri-apps/api/webview'
import { onBeforeRouteLeave, onBeforeRouteUpdate, useRoute, useRouter } from 'vue-router'
import CascadingFilter from '../components/CascadingFilter.vue'
import PageHeader from '../components/PageHeader.vue'
import PhotoGallery from '../components/PhotoGallery.vue'
import PhotoImportDialog from '../components/PhotoImportDialog.vue'
import CollectionWorkspace from '../components/CollectionWorkspace.vue'
import CollectionActions from '../components/CollectionActions.vue'
import Glyph from '../components/Glyph.vue'
import FilmArtwork from '../components/FilmArtwork.vue'
import RollCover from '../components/RollCover.vue'
import type {
  Camera,
  Film,
  ImportAnalysisItem,
  ImportConflictAction,
  ImportDraft,
  ImportResult,
  LabPreview,
  LabPreviewState,
  LibraryStatus,
  Photo,
  PhotoImportEntry,
  PhotoVersion,
  RollDetail,
  RollSummary,
} from '../types'
import { errorMessage as formatError } from '../utils/errors'
import { compactFilmTypeLabel, FILM_TYPES, filmDisplayName } from '../utils/films'
import { isSupportedPhotoPath, PHOTO_EXTENSIONS } from '../utils/photos'

const route = useRoute()
const router = useRouter()
const descending = ref(true)
let requestId = 0
function canLeaveForm() {
  return !(isEditing.value || currentView.value === 'add') || confirm('放弃未保存的编辑并离开？')
}
onBeforeRouteLeave(() => !(isBusy.value || importBusy.value) && canLeaveForm())
onBeforeRouteUpdate(canLeaveForm)

function restoreSelection() {
  const saved = Number(localStorage.getItem('studio.roll'))
  const item = filteredRolls.value.find(row => row.id === saved) || filteredRolls.value[0]
  if (item) void openRollDetail(item.id, false)
}


const rolls = ref<RollSummary[]>([])
const cameras = ref<Camera[]>([])
const films = ref<Film[]>([])
const currentView = ref<'grid' | 'add' | 'detail'>('grid')
const selectedRoll = ref<RollDetail | null>(null)
const isEditing = ref(false)
const isDraggingFiles = ref(false)
const isLoading = ref(false)
const isBusy = ref(false)
const visibleError = ref('')
const visibleInfo = ref('')
const activePhotoVersion = ref<PhotoVersion>('edit')
const labPreviews = ref<Record<number, LabPreviewState>>({})
const thumbnailPreviews = ref<Record<string, LabPreviewState>>({})
const imageErrors = ref<Record<string, string>>({})
let unlistenDragDrop: (() => void) | null = null

const draftFilmBrand = ref('')
const draftFilmName = ref('')
const draftFilmType = ref('')
const draftCameraBrand = ref('')
const draftCameraModel = ref('')
const draftScanner = ref('')
const draftShotYear = ref('')
const draftShotMonth = ref('')

const activeFilmBrand = ref('')
const activeFilmName = ref('')
const activeFilmType = ref('')
const activeCameraBrand = ref('')
const activeCameraModel = ref('')
const activeScanner = ref('')
const activeShotYear = ref('')
const activeShotMonth = ref('')

const formFilmId = ref<number | null>(null)
const formCameraId = ref<number | null>(null)
const formShotMonth = ref('')
const formCity = ref('')
const formScanner = ref('')
const formNote = ref('')

const editFilmId = ref<number | null>(null)
const editCameraId = ref<number | null>(null)
const editShotMonth = ref('')
const editCity = ref('')
const editScanner = ref('')
const editNote = ref('')

const importDialogOpen = ref(false)
const importVersion = ref<PhotoVersion>('edit')
const importItems = ref<ImportAnalysisItem[]>([])
const importError = ref('')
const importBusy = ref(false)
const libraryAvailable = ref(false)

const editCount = computed(() => selectedRoll.value?.photos.filter(photo => photo.editScanPath).length ?? 0)
const labCount = computed(() => selectedRoll.value?.photos.filter(photo => photo.labScanPath).length ?? 0)
const activeVersionCount = computed(() => activePhotoVersion.value === 'lab' ? labCount.value : editCount.value)

const cameraRollCounts = computed(() => {
  const counts = new Map<number, number>()
  for (const roll of rolls.value) counts.set(roll.cameraId, (counts.get(roll.cameraId) ?? 0) + 1)
  return counts
})

const filmCameras = computed(() => cameras.value.filter(camera => camera.cameraType === 'film'))

const sortedCameras = computed(() => [...filmCameras.value].sort((a, b) =>
  (cameraRollCounts.value.get(b.id) ?? 0) - (cameraRollCounts.value.get(a.id) ?? 0)
  || a.brand.localeCompare(b.brand)
  || a.model.localeCompare(b.model)
  || a.id - b.id
))

function thumbnailKey(photo: Photo, version: PhotoVersion) {
  return `${version}:${photo.id}`
}

function chooseDefaultPhotoVersion(photos: Photo[]) {
  activePhotoVersion.value = photos.some(photo => photo.editScanPath)
    ? 'edit'
    : photos.some(photo => photo.labScanPath)
      ? 'lab'
      : 'edit'
}

async function loadLabPreview(photo: Photo): Promise<string | undefined> {
  if (!photo.labScanPath) return
  const existing = labPreviews.value[photo.id]
  if (existing?.previewPath) return existing.previewPath
  labPreviews.value[photo.id] = { loading: true }
  try {
    const preview = await invoke<LabPreview>('get_lab_preview', { photoId: photo.id })
    labPreviews.value[photo.id] = { loading: false, previewPath: preview.previewPath }
    return preview.previewPath
  } catch (error) {
    labPreviews.value[photo.id] = { loading: false, error: formatError(error, '原始扫描图片无法读取') }
  }
}

async function loadPhotoThumbnail(photo: Photo, version: PhotoVersion) {
  const source = version === 'lab' ? photo.labScanPath : photo.editScanPath
  if (!source) return
  const key = thumbnailKey(photo, version)
  const existing = thumbnailPreviews.value[key]
  if (existing?.loading || existing?.previewPath) return
  thumbnailPreviews.value[key] = { loading: true }
  try {
    const preview = await invoke<LabPreview>('get_photo_thumbnail', { photoId: photo.id, version })
    thumbnailPreviews.value[key] = { loading: false, previewPath: preview.previewPath }
  } catch (error) {
    thumbnailPreviews.value[key] = { loading: false, error: formatError(error, '影像缩略图无法生成') }
  }
}

function retryPhotoThumbnail(photo: Photo, version: PhotoVersion) {
  const key = thumbnailKey(photo, version)
  delete thumbnailPreviews.value[key]
  delete imageErrors.value[key]
  void loadPhotoThumbnail(photo, version)
}

function switchPhotoVersion(version: PhotoVersion) {
  activePhotoVersion.value = version
}

function handleVersionImageError(photo: Photo, version: PhotoVersion) {
  const reason = version === 'lab' ? '原始扫描预览无法显示' : '调色图不存在或图片无法读取'
  imageErrors.value = { ...imageErrors.value, [`${version}:${photo.id}`]: reason }
}

async function fetchRolls() {
  isLoading.value = true
  visibleError.value = ''
  try {
    const [rollData, cameraData, filmData, library] = await Promise.all([
      invoke<RollSummary[]>('get_rolls'),
      invoke<Camera[]>('get_cameras'),
      invoke<Film[]>('get_films'),
      invoke<LibraryStatus>('get_library_status')
    ])
    rolls.value = rollData
    cameras.value = cameraData
    films.value = filmData
    libraryAvailable.value = library.available

    if (!formCameraId.value && sortedCameras.value.length > 0) {
      formCameraId.value = sortedCameras.value[0].id
    }
    if (!formFilmId.value && films.value.length > 0) {
      formFilmId.value = films.value[0].id
    }

    if (selectedRoll.value) {
      const updated = rolls.value.find(roll => roll.id === selectedRoll.value?.id)
      if (updated) {
        selectedRoll.value = { ...selectedRoll.value, ...updated }
      }
    }

  } catch (err) {
    console.error('Failed to fetch rolls:', err)
    visibleError.value = formatError(err, '无法读取拍摄卷数据')
  } finally {
    isLoading.value = false
  }
}

async function refreshLibraryAvailability() {
  try {
    libraryAvailable.value = (await invoke<LibraryStatus>('get_library_status')).available
  } catch (error) {
    visibleError.value = formatError(error, '无法读取图库设置')
  }
}

const availableFilmBrands = computed(() => {
  return Array.from(new Set(rolls.value.map(roll => roll.filmBrand))).sort()
})

const availableFilmNames = computed(() => {
  return Array.from(new Set(
    rolls.value
      .filter(roll => roll.filmBrand === draftFilmBrand.value)
      .map(roll => roll.filmName)
  )).sort()
})

const filmFilterOptions = computed(() => availableFilmBrands.value.map(brand => ({
  value: brand,
  label: brand,
  items: Array.from(new Set(
    rolls.value
      .filter(roll => roll.filmBrand === brand)
      .map(roll => roll.filmName)
  )).sort().map(name => ({ value: name, label: filmDisplayName(brand, name) })),
})))

const availableShotYears = computed(() => Array.from(new Set(
  rolls.value
    .map(roll => roll.shotMonth?.match(/^(\d{4})-(\d{2})$/)?.[1])
    .filter((year): year is string => Boolean(year))
)).sort((a, b) => b.localeCompare(a)))

const availableShotMonths = computed(() => Array.from(new Set(
  rolls.value
    .map(roll => roll.shotMonth?.match(/^(\d{4})-(\d{2})$/))
    .filter(match => match?.[1] === draftShotYear.value)
    .map(match => match![2])
)).sort())

const dateFilterOptions = computed(() => availableShotYears.value.map(year => ({
  value: year,
  label: `${year} 年`,
  items: Array.from(new Set(
    rolls.value
      .map(roll => roll.shotMonth?.match(/^(\d{4})-(\d{2})$/))
      .filter(match => match?.[1] === year)
      .map(match => match![2])
  )).sort().map(month => ({ value: month, label: `${Number(month)} 月` })),
})))

const availableCameraBrands = computed(() => {
  return Array.from(new Set(filmCameras.value.map(camera => camera.brand))).sort()
})

const availableCameraModels = computed(() => {
  return Array.from(new Set(filmCameras.value.map(camera => camera.model))).sort()
})

const availableScanners = computed(() => Array.from(new Set(
  rolls.value.map(roll => roll.scanner).filter((scanner): scanner is string => Boolean(scanner))
)).sort())

const filmTypeFilterOptions = computed(() => FILM_TYPES.map(type => ({
  value: type,
  label: compactFilmTypeLabel(type),
  items: [],
})))

const cameraBrandFilterOptions = computed(() => availableCameraBrands.value.map(brand => ({ value: brand, label: brand, items: [] })))
const cameraModelFilterOptions = computed(() => availableCameraModels.value.map(model => ({ value: model, label: model, items: [] })))
const scannerFilterOptions = computed(() => availableScanners.value.map(scanner => ({ value: scanner, label: scanner, items: [] })))

const filteredRolls = computed(() => {
  return [...rolls.value]
    .filter(roll => {
      const matchFilmBrand = activeFilmBrand.value ? roll.filmBrand === activeFilmBrand.value : true
      const matchFilmName = activeFilmName.value ? roll.filmName === activeFilmName.value : true
      const matchFilmType = activeFilmType.value ? roll.filmType === activeFilmType.value : true
      const matchCameraBrand = activeCameraBrand.value ? roll.cameraBrand === activeCameraBrand.value : true
      const matchCameraModel = activeCameraModel.value ? roll.cameraModel === activeCameraModel.value : true
      const matchScanner = activeScanner.value ? roll.scanner === activeScanner.value : true
      const matchShotYear = activeShotYear.value ? roll.shotMonth?.startsWith(`${activeShotYear.value}-`) : true
      const matchShotMonth = activeShotYear.value && activeShotMonth.value
        ? roll.shotMonth === `${activeShotYear.value}-${activeShotMonth.value}`
        : true
      return matchFilmBrand && matchFilmName && matchFilmType && matchCameraBrand && matchCameraModel && matchScanner && matchShotYear && matchShotMonth
    })
    .sort((a, b) => {
      if (Boolean(a.shotMonth) !== Boolean(b.shotMonth)) return a.shotMonth ? -1 : 1
      return descending.value ? b.index - a.index : a.index - b.index
    })
})

function applyFilters() {
  activeFilmBrand.value = draftFilmBrand.value
  activeFilmName.value = draftFilmName.value
  activeFilmType.value = draftFilmType.value
  activeCameraBrand.value = draftCameraBrand.value
  activeCameraModel.value = draftCameraModel.value
  activeScanner.value = draftScanner.value
  activeShotYear.value = draftShotYear.value
  activeShotMonth.value = draftShotMonth.value
  if (!filteredRolls.value.some(row => row.id === selectedRoll.value?.id)) {
    if (filteredRolls.value.length) void openRollDetail(filteredRolls.value[0].id)
    else void backToGrid()
  }
}

function resetFilters() {
  draftFilmBrand.value = ''
  draftFilmName.value = ''
  draftFilmType.value = ''
  draftCameraBrand.value = ''
  draftCameraModel.value = ''
  draftScanner.value = ''
  draftShotYear.value = ''
  draftShotMonth.value = ''
  activeFilmBrand.value = ''
  activeFilmName.value = ''
  activeFilmType.value = ''
  activeCameraBrand.value = ''
  activeCameraModel.value = ''
  activeScanner.value = ''
  activeShotYear.value = ''
  activeShotMonth.value = ''
  if (!selectedRoll.value) restoreSelection()
}

function resetAddForm() {
  formFilmId.value = films.value[0]?.id ?? null
  formCameraId.value = sortedCameras.value[0]?.id ?? null
  formShotMonth.value = ''
  formCity.value = ''
  formScanner.value = ''
  formNote.value = ''
}

function resetEditForm(roll: RollDetail) {
  editFilmId.value = roll.filmId
  editCameraId.value = roll.cameraId
  editShotMonth.value = roll.shotMonth || ''
  editCity.value = roll.city || ''
  editScanner.value = roll.scanner || ''
  editNote.value = roll.note || ''
}

function openAddForm() {
  if (sortedCameras.value.length === 0) {
    visibleError.value = '请先在器材页添加至少一台胶片相机'
    return
  }
  requestId++
  isLoading.value = false
  resetAddForm()
  currentView.value = 'add'
}

async function openRollDetail(rollId: number, syncRoute = true) {
  const request = ++requestId
  isLoading.value = true
  visibleError.value = ''
  try {
    const roll = await invoke<RollDetail>('get_roll_detail', { id: rollId })
    if (request !== requestId) return
    visibleInfo.value = ''
    selectedRoll.value = { ...roll, photos: roll.photos || [] }
    labPreviews.value = {}
    thumbnailPreviews.value = {}
    imageErrors.value = {}
    chooseDefaultPhotoVersion(selectedRoll.value.photos)
    resetEditForm(selectedRoll.value)
    isEditing.value = false
    localStorage.setItem('studio.roll', String(selectedRoll.value.id))
    currentView.value = 'detail'
    if (syncRoute && String(route.query.roll || '') !== String(rollId)) {
      await router.push({ name: 'rolls', query: { ...route.query, new: undefined, roll: String(rollId) } })
    }
  } catch (err) {
    if (request !== requestId) return
    console.error('Failed to fetch roll detail:', err)
    visibleError.value = formatError(err, '读取拍摄卷详情失败')
  } finally {
    if (request === requestId) isLoading.value = false
  }
}

function viewDetail(roll: RollSummary) {
  void openRollDetail(roll.id)
}

async function backToGrid(syncRoute = true) {
  ++requestId
  isLoading.value = false
  currentView.value = 'grid'
  selectedRoll.value = null
  labPreviews.value = {}
  thumbnailPreviews.value = {}
  imageErrors.value = {}
  isEditing.value = false
  isDraggingFiles.value = false
  if (syncRoute && (route.query.roll || route.query.new)) {
    await router.replace({ name: 'rolls' })
  }
}

async function backFromDetail() {
  const cameraId = Number(route.query.camera)
  if (route.query.from === 'camera' && Number.isInteger(cameraId) && cameraId > 0) {
    await router.replace({ name: 'cameras', query: { camera: String(cameraId) } })
    return
  }
  const filmId = Number(route.query.film)
  if (route.query.from === 'film' && Number.isInteger(filmId) && filmId > 0) {
    await router.replace({ name: 'films', query: { film: String(filmId) } })
    return
  }
  await backToGrid()
}

async function handleAddRoll() {
  if (!formCameraId.value || !formFilmId.value) {
    visibleError.value = '请先添加相机并选择胶片型号'
    return
  }

  isBusy.value = true
  visibleError.value = ''
  try {
    const newRollId = await invoke<number>('add_roll', {
      cameraId: formCameraId.value,
      filmStockId: formFilmId.value,
      shotMonth: formShotMonth.value || null,
      city: formCity.value || null,
      scanner: formScanner.value || null,
      note: formNote.value || null
    })
    resetAddForm()
    await fetchRolls()
    const created = rolls.value.find(roll => roll.id === newRollId)
    if (created) {
      await openRollDetail(created.id)
    } else {
      backToGrid()
    }
  } catch (err) {
    console.error('Failed to add roll:', err)
    visibleError.value = formatError(err, '新增拍摄卷失败')
  } finally {
    isBusy.value = false
  }
}

async function handleUpdateRoll() {
  if (!selectedRoll.value || !editFilmId.value || !editCameraId.value) {
    visibleError.value = '请选择有效的相机和胶片型号'
    return
  }

  isBusy.value = true
  visibleError.value = ''
  try {
    const selectedId = selectedRoll.value.id
    await invoke('update_roll', {
      id: selectedRoll.value.id,
      cameraId: editCameraId.value,
      filmStockId: editFilmId.value,
      shotMonth: editShotMonth.value || null,
      city: editCity.value || null,
      scanner: editScanner.value || null,
      note: editNote.value || null
    })
    isEditing.value = false
    await fetchRolls()
    await openRollDetail(selectedId)
  } catch (err) {
    console.error('Failed to update roll:', err)
    visibleError.value = formatError(err, '更新拍摄卷失败')
  } finally {
    isBusy.value = false
  }
}

async function handleDeleteRoll() {
  if (!selectedRoll.value) return
  if (!confirm(`确定删除第 ${selectedRoll.value.index} 卷吗？关联照片记录会一并删除，正式图库文件仍会保留。`)) return

  isBusy.value = true
  visibleError.value = ''
  try {
    const position = Math.max(0, filteredRolls.value.findIndex(row => row.id === selectedRoll.value?.id))
    await invoke('delete_roll', { id: selectedRoll.value.id })
    const cameraId = Number(route.query.camera)
    const filmId = Number(route.query.film)
    const hasParent = (route.query.from === 'camera' && Number.isInteger(cameraId) && cameraId > 0)
      || (route.query.from === 'film' && Number.isInteger(filmId) && filmId > 0)
    if (hasParent) isBusy.value = false
    await backFromDetail()
    if (!hasParent) {
      await fetchRolls()
      const next = filteredRolls.value[Math.min(position, filteredRolls.value.length - 1)]
      if (next) await openRollDetail(next.id, false)
    }
    visibleInfo.value = '拍摄卷已删除，其余拍摄卷已按全局顺序重新编号。'
  } catch (err) {
    console.error('Failed to delete roll:', err)
    visibleError.value = formatError(err, '删除拍摄卷失败')
  } finally {
    isBusy.value = false
  }
}

function getFilmOptionLabel(film: Film) {
  return filmDisplayName(film.brand, film.name)
}

function getCameraOptionLabel(camera: Camera) {
  return `${camera.brand} ${camera.model}`
}

async function analyzeImport(version: PhotoVersion, drafts: ImportDraft[]) {
  if (!selectedRoll.value) return []
  return invoke<Omit<ImportAnalysisItem, 'conflictAction'>[]>('analyze_photo_import', {
    rollId: selectedRoll.value.id,
    version,
    drafts,
  })
}

function mergeImportAnalysis(
  analyzed: Omit<ImportAnalysisItem, 'conflictAction'>[],
  previous: ImportAnalysisItem[] = [],
) {
  return analyzed.map(item => {
    const oldAction = previous.find(previousItem => previousItem.sourcePath === item.sourcePath)?.conflictAction
    return {
      ...item,
      conflictAction: item.existingVersion
        ? oldAction && oldAction !== 'add' ? oldAction : 'ask'
        : 'add',
    } satisfies ImportAnalysisItem
  })
}

async function openImportReview(version: PhotoVersion, filePaths: string[]) {
  const imagePaths = filePaths.filter(isSupportedPhotoPath)
  if (imagePaths.length === 0) {
    visibleError.value = '所选内容中没有支持的图片文件'
    return
  }
  visibleError.value = ''
  visibleInfo.value = ''
  importError.value = ''
  importItems.value = []
  importVersion.value = version
  importBusy.value = true
  importDialogOpen.value = true
  try {
    const analyzed = await analyzeImport(version, imagePaths.map(sourcePath => ({ sourcePath })))
    importItems.value = mergeImportAnalysis(analyzed)
  } catch (error) {
    importError.value = formatError(error, '无法检查待导入图片')
  } finally {
    importBusy.value = false
  }
}

async function selectAndImportPhotos(version: PhotoVersion) {
  if (!selectedRoll.value) return
  if (!libraryAvailable.value) {
    visibleError.value = '尚未设置可用的图库目录，请先在设置的“图库”中选择位置。'
    return
  }

  try {
    const selected = await open({
      multiple: true,
      filters: [
        {
          name: version === 'lab' ? '原始扫描图片' : '调色图片',
          extensions: PHOTO_EXTENSIONS[version]
        }
      ]
    })

    if (!selected) return
    const filePaths = Array.isArray(selected) ? selected : [selected]
    await openImportReview(version, filePaths)
  } catch (err) {
    console.error('Failed to import photos:', err)
    visibleError.value = formatError(err, '选择照片失败')
  }
}

function updateImportFrame(index: number, value?: number) {
  const item = importItems.value[index]
  if (!item) return
  const match = selectedRoll.value?.photos.find(p => p.frameNumber === value)
  const lab = importVersion.value === 'lab'
  const existingVersion = Boolean(lab ? match?.labScanPath : match?.editScanPath)
  importItems.value[index] = {
    ...item, frameNumber: value, issue: undefined, existingVersion,
    pairedVersion: Boolean(lab ? match?.editScanPath : match?.labScanPath),
    conflictAction: existingVersion ? 'ask' : 'add',
  }
}

function updateImportAction(index: number, value: ImportConflictAction) {
  const item = importItems.value[index]
  if (!item) return
  importItems.value[index] = { ...item, conflictAction: value }
}

function closeImportDialog() {
  if (importBusy.value) return
  importDialogOpen.value = false
  importItems.value = []
  importError.value = ''
}

async function confirmPhotoImport() {
  if (!selectedRoll.value) return
  if (importItems.value.some(item => item.conflictAction === 'cancel')) {
    closeImportDialog()
    visibleInfo.value = '已取消整批导入，未写入任何数据。'
    return
  }
  importBusy.value = true
  importError.value = ''
  try {
    const analyzed = await analyzeImport(importVersion.value, importItems.value.map(item => ({
      sourcePath: item.sourcePath,
      frameNumber: item.frameNumber,
    })))
    importItems.value = mergeImportAnalysis(analyzed, importItems.value)
    const issue = importItems.value.find(item => item.issue)?.issue
    if (issue) {
      importError.value = `请修正后重试：${issue}`
      return
    }
    const unresolved = importItems.value.find(item => item.existingVersion && !['skip', 'replace'].includes(item.conflictAction))
    if (unresolved) {
      importError.value = `Frame ${String(unresolved.frameNumber).padStart(2, '0')} 已有同版本图片，请选择跳过、替换或取消。`
      return
    }
    const entries: PhotoImportEntry[] = importItems.value.map(item => ({
      sourcePath: item.sourcePath,
      frameNumber: item.frameNumber!,
      conflictAction: item.conflictAction,
    }))
    const result = await invoke<ImportResult>('import_photo_versions', {
      rollId: selectedRoll.value.id,
      version: importVersion.value,
      entries,
    })
    const rollId = selectedRoll.value.id
    const importedVersion = importVersion.value
    importDialogOpen.value = false
    importItems.value = []
    labPreviews.value = {}
    thumbnailPreviews.value = {}
    imageErrors.value = {}
    await fetchRolls()
    await openRollDetail(rollId)
    switchPhotoVersion(importedVersion)
    visibleInfo.value = `整批导入完成：新增 ${result.importedCount}，配对或替换 ${result.updatedCount}，跳过 ${result.skippedCount}。`
  } catch (error) {
    importError.value = formatError(error, '导入失败，整批未写入')
  } finally {
    importBusy.value = false
  }
}

async function setupNativeDragDrop() {
  try {
    unlistenDragDrop = await getCurrentWebview().onDragDropEvent(event => {
      if (currentView.value !== 'detail' || !selectedRoll.value || isEditing.value || isBusy.value || importDialogOpen.value || document.querySelector('dialog[open],.settings-overlay')) return

      if (event.payload.type === 'enter') {
        isDraggingFiles.value = true
        return
      }

      if (event.payload.type === 'leave') {
        isDraggingFiles.value = false
        return
      }

      if (event.payload.type === 'drop') {
        isDraggingFiles.value = false
        if (!libraryAvailable.value) {
          visibleError.value = '尚未设置可用的图库目录，暂时不能导入照片。'
          return
        }
        const paths = event.payload.paths.filter(isSupportedPhotoPath)
        const inferredVersion: PhotoVersion = paths.some(path => /\.tiff?$/i.test(path))
          ? 'lab'
          : activePhotoVersion.value
        void openImportReview(inferredVersion, paths).catch(err => {
          console.error('Failed to import dropped photos:', err)
          visibleError.value = formatError(err, '拖入照片失败，本批次未写入')
        })
      }
    })
  } catch (err) {
    console.warn('Native drag-and-drop listener is unavailable:', err)
    visibleError.value = formatError(err, '系统拖拽导入不可用，请使用导入按钮选择文件')
  }
}

async function toggleFavorite(photo: Photo) {
  const next = !photo.isFavorite
  try {
    await invoke('toggle_photo_favorite', {
      photoId: photo.id,
      isFavorite: next
    })
    photo.isFavorite = next
    await fetchRolls()
  } catch (err) {
    console.error('Failed to update favorite status:', err)
    visibleError.value = formatError(err, '更新收藏状态失败')
  }
}

async function revealPhotoOriginalLocation() {
  visibleError.value = ''
  if (!selectedRoll.value || activeVersionCount.value === 0) {
    visibleError.value = '当前图片版本还没有可打开的图库目录。'
    return
  }
  try {
    await invoke<string>('get_roll_media_directory', {
      rollId: selectedRoll.value.id,
      version: activePhotoVersion.value,
    })
  } catch (error) {
    visibleError.value = formatError(error, '无法打开图片原始位置')
  }
}

async function deletePhoto(photoId: number) {
  const current = selectedRoll.value
  const photo = current?.photos.find(item => item.id === photoId)
  if (!current || !photo) return
  const label = `第 ${current.index} 卷 · 第 ${photo.frameNumber ?? '?'} 帧`
  if (!confirm(`确认删除照片记录？\n${label}\n扫描图和调色图的关联将同时移除，正式文件会保留。`)) return
  isBusy.value = true
  visibleError.value = ''
  try {
    await invoke('delete_photo', { photoId })
    if (selectedRoll.value) {
      selectedRoll.value.photos = selectedRoll.value.photos.filter(photo => photo.id !== photoId)
    }
    const remainingPreviews = { ...labPreviews.value }
    delete remainingPreviews[photoId]
    labPreviews.value = remainingPreviews
    for (const version of ['lab', 'edit'] as const) {
      delete thumbnailPreviews.value[`${version}:${photoId}`]
      delete imageErrors.value[`${version}:${photoId}`]
    }
    await fetchRolls()
    visibleInfo.value = '照片记录已删除；正式图库文件已保留。'
  } catch (err) {
    console.error('Failed to delete photo:', err)
    const message = formatError(err, '移除照片记录失败')
    if (message.includes('已移除') && selectedRoll.value) {
      await fetchRolls()
      await openRollDetail(selectedRoll.value.id, false)
    }
    visibleError.value = message
  } finally {
    isBusy.value = false
  }
}

watch(draftFilmBrand, () => {
  if (!availableFilmNames.value.includes(draftFilmName.value)) {
    draftFilmName.value = ''
  }
})

watch(draftShotYear, () => {
  if (!availableShotMonths.value.includes(draftShotMonth.value)) {
    draftShotMonth.value = ''
  }
})

watch(
  () => route.query.roll,
  newValue => {
    const newId = Number(newValue)
    if (!Number.isInteger(newId) || newId <= 0) {
      if (currentView.value !== 'grid') {
        backToGrid(false)
      }
      return
    }
    if (selectedRoll.value?.id === newId && currentView.value === 'detail') return
    void openRollDetail(newId, false)
  },
)

onMounted(() => {
  void fetchRolls().then(() => {
    const id = Number(route.query.roll)
    if (rolls.value.some(item => item.id === id)) void openRollDetail(id, false)
    else if (route.query.new) {
      openAddForm()
      const camera = sortedCameras.value.find(item => item.id === Number(route.query.new))
      if (camera) formCameraId.value = camera.id
    } else restoreSelection()
  })
  setupNativeDragDrop()
  window.addEventListener('goshootfilm:library-changed', refreshLibraryAvailability)
})

onUnmounted(() => {
  window.removeEventListener('goshootfilm:library-changed', refreshLibraryAvailability)
  if (unlistenDragDrop) {
    unlistenDragDrop()
    unlistenDragDrop = null
  }
})
</script>

<template>
  <CollectionWorkspace v-model:descending="descending" title="拍摄卷" create="新建卷"
    :selected="selectedRoll?.id" :listing="currentView === 'grid'" :total="rolls.length" :count="filteredRolls.length"
    :locked="isBusy || importBusy || isEditing || currentView === 'add'" :loading="isLoading" :info="visibleInfo" :error="visibleError"
    @add="openAddForm" @clear="visibleInfo = visibleError = ''">
    <template #filters>
        <CascadingFilter
          v-model:model-group="draftFilmBrand"
          v-model:model-item="draftFilmName"
          :options="filmFilterOptions"
          label="胶卷型号筛选"
          all-label="全部胶卷型号"
          child-all-label="全部型号"
        />
        <CascadingFilter v-model:model-group="draftFilmType" :options="filmTypeFilterOptions" label="胶卷类型筛选" all-label="全部类型" single />
        <CascadingFilter v-model:model-group="draftCameraBrand" :options="cameraBrandFilterOptions" label="设备品牌筛选" all-label="全部设备品牌" single />
        <CascadingFilter v-model:model-group="draftCameraModel" :options="cameraModelFilterOptions" label="设备型号筛选" all-label="全部设备型号" single />
        <CascadingFilter v-model:model-group="draftScanner" :options="scannerFilterOptions" label="扫描仪筛选" all-label="全部扫描仪" single />
        <CascadingFilter
          v-model:model-group="draftShotYear"
          v-model:model-item="draftShotMonth"
          :options="dateFilterOptions"
          label="拍摄时间筛选"
          all-label="全部拍摄时间"
          child-all-label="全年"
          align-end
        />
        <button class="primary-btn" @click="applyFilters">确定</button>
        <button class="secondary-btn fixed-action" @click="resetFilters">重置筛选</button>
    </template>
    <template #list>
      <button v-for="roll in filteredRolls" :key="roll.id" class="entry" :aria-current="roll.id === selectedRoll?.id" @click="viewDetail(roll)">
        <RollCover v-if="roll.coverPath" :key="roll.coverPath" :roll-id="roll.id" has-cover :alt="roll.city || roll.cameraInfo" />
        <FilmArtwork v-else :brand="roll.filmBrand" :name="roll.filmName" />
        <div class="grow">
          <strong class="roll-stock" :title="roll.filmInfo">{{ filmDisplayName(roll.filmBrand, roll.filmName) }}</strong>
          <div class="row">
            <span class="number">{{ String(roll.index).padStart(3, '0') }}</span>
            <small class="grow ellipsis" :title="roll.city">{{ roll.city || '未记录地点' }}</small>
            <small>{{ roll.photoCount }} 张</small>
          </div>
          <small class="ellipsis">{{ roll.shotMonth || '未记录' }}　·　{{ roll.cameraInfo }}</small>
        </div>
      </button>
    </template>

    <div v-if="currentView === 'add'" class="stack">
      <PageHeader title="新增拍摄卷" show-back @back="selectedRoll ? currentView = 'detail' : backToGrid()" />

      <div class="form-panel">
        <label>
          <span>胶卷型号 *</span>
          <select v-model.number="formFilmId">
            <option v-for="film in films" :key="film.id" :value="film.id">{{ getFilmOptionLabel(film) }}</option>
          </select>
        </label>
        <label>
          <span>使用设备 *</span>
          <select v-model.number="formCameraId">
            <option v-for="camera in sortedCameras" :key="camera.id" :value="camera.id">{{ getCameraOptionLabel(camera) }}</option>
          </select>
        </label>
        <label>
          <span>拍摄日期</span>
          <input v-model="formShotMonth" type="month" />
        </label>
        <label>
          <span>地点</span>
          <input v-model="formCity" placeholder="杭州 / 北京" />
        </label>
        <label>
          <span>扫描仪</span>
          <input v-model="formScanner" placeholder="Epson V850 / Noritsu HS-1800" />
        </label>
        <label class="full-width">
          <span>备注</span>
          <textarea v-model="formNote"></textarea>
        </label>
        <div class="form-actions full-width">
          <button class="primary-btn" :disabled="isBusy" @click="handleAddRoll">保存</button>
          <button class="secondary-btn" @click="selectedRoll ? currentView = 'detail' : backToGrid()">取消</button>
        </div>
      </div>
    </div>


    <template v-else-if="selectedRoll">
      <button v-if="route.query.from" class="secondary-btn" @click="backFromDetail">← 返回{{ route.query.from === 'camera' ? '器材' : '胶卷型号' }}</button>
      <button v-else class="compact secondary-btn" @click="backToGrid()">☰ 拍摄卷</button>
      <div v-if="!isEditing" class="collection-heading row wrap">
        <RouterLink :to="{ name: 'films', query: { film: selectedRoll.filmId } }" aria-label="查看胶卷型号">
          <FilmArtwork :brand="selectedRoll.filmBrand" :name="selectedRoll.filmName"/>
        </RouterLink>
        <div class="grow">
          <div class="row wrap">
            <span class="number">第 {{ String(selectedRoll.index).padStart(3, '0') }} 卷</span>
            <RouterLink :to="{ name: 'films', query: { film: selectedRoll.filmId } }"><h1>{{ filmDisplayName(selectedRoll.filmBrand, selectedRoll.filmName) }} ›</h1></RouterLink>
          </div>
          <div class="row wrap muted">
            <RouterLink :to="{ name: 'cameras', query: { camera: selectedRoll.cameraId } }"><Glyph name="camera"/> {{ selectedRoll.cameraInfo }}</RouterLink>
            <span>{{ selectedRoll.shotMonth || '未记录月份' }}</span>
            <span>{{ selectedRoll.city || '未记录地点' }}</span>
            <span v-if="selectedRoll.scanner">{{ selectedRoll.scanner }}</span>
            <span>{{ selectedRoll.photos.length }} 张　/　{{ selectedRoll.photos.filter(p => p.isFavorite).length }} 张收藏</span>
          </div>
        </div>
        <CollectionActions :busy="isBusy || isLoading" :available="libraryAvailable" :version="activePhotoVersion" original="扫描"
          @edit="resetEditForm(selectedRoll); isEditing = true" @remove="handleDeleteRoll" @import="selectAndImportPhotos"/>
      </div>
      <details v-if="selectedRoll.note && !isEditing" class="note"><summary>备注</summary>{{ selectedRoll.note }}</details>
        <div v-if="isEditing" class="form-panel detail-panel">
          <label>
            <span>胶卷型号</span>
            <select v-model.number="editFilmId">
              <option v-for="film in films" :key="film.id" :value="film.id">{{ getFilmOptionLabel(film) }}</option>
            </select>
          </label>
          <label>
            <span>使用设备</span>
            <select v-model.number="editCameraId">
              <option v-for="camera in sortedCameras" :key="camera.id" :value="camera.id">{{ getCameraOptionLabel(camera) }}</option>
            </select>
          </label>
          <label>
            <span>拍摄日期</span>
            <input v-model="editShotMonth" type="month" />
          </label>
          <label>
            <span>地点</span>
            <input v-model="editCity" />
          </label>
          <label>
            <span>扫描仪</span>
            <input v-model="editScanner" />
          </label>
          <label class="full-width">
            <span>备注</span>
            <textarea v-model="editNote"></textarea>
          </label>
          <div class="form-actions full-width">
            <button class="primary-btn" :disabled="isBusy" @click="handleUpdateRoll">保存</button>
            <button class="secondary-btn" @click="isEditing = false">取消</button>
          </div>
        </div>

      <div v-if="!isEditing" class="drop-zone" :class="{ 'drag-active': isDraggingFiles }">
          <PhotoGallery
            :photos="selectedRoll.photos"
            :version="activePhotoVersion"
            :previews="thumbnailPreviews"
            :image-errors="imageErrors"
            :busy="isBusy"
            @update:version="switchPhotoVersion"
            @directory="revealPhotoOriginalLocation"
            :resolve="async (photo, version) => version === 'lab' ? loadLabPreview(photo) : photo.editScanPath"
            @favorite="toggleFavorite"
            @delete="deletePhoto"
            @image-error="handleVersionImageError"
            @request-preview="loadPhotoThumbnail"
            @retry-preview="retryPhotoThumbnail"
          />

      </div>
    </template>
    <div v-else-if="!isLoading" class="empty-state">
      <button v-if="!sortedCameras.length" class="primary-btn" @click="router.push('/cameras')">登记胶片机身</button>
      <button v-else-if="!rolls.length" class="primary-btn" @click="openAddForm">新建第一卷</button>
      <span v-else>请选择拍摄卷</span>　<RouterLink to="/albums">数码相册 ›</RouterLink>
    </div>

    <PhotoImportDialog
      :open="importDialogOpen"
      :version="importVersion"
      :items="importItems"
      :busy="importBusy"
      :error="importError"
      @close="closeImportDialog"
      @update-frame="updateImportFrame"
      @update-action="updateImportAction"
      @confirm="confirmPhotoImport"
    />
  </CollectionWorkspace>
</template>

<style scoped>
.roll-stock {
  display: -webkit-box;
  overflow: hidden;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
  overflow-wrap: anywhere;
  white-space: normal;
  line-height: 1.3;
  margin-bottom: 4px;
}
</style>
