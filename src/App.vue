<script setup lang="ts">
import { onMounted, ref, shallowRef } from 'vue'
import { getIdentifier, getVersion } from '@tauri-apps/api/app'
import { invoke } from '@tauri-apps/api/core'
import { open } from '@tauri-apps/plugin-dialog'
import { check, type Update } from '@tauri-apps/plugin-updater'
import { relaunch } from '@tauri-apps/plugin-process'
import { useRoute, useRouter } from 'vue-router'
import Glyph from './components/Glyph.vue'
import AppTitleBar from './components/AppTitleBar.vue'
import MobileSyncSettings from './components/MobileSyncSettings.vue'
import UpdateDialog from './components/UpdateDialog.vue'
import type { LibraryMigrationResult, LibraryStatus } from './types'
import { errorMessage } from './utils/errors'

const router = useRouter()
const route = useRoute()
const libraryStatus = ref<LibraryStatus>()
const preview = ref(false)
const settingsDialogOpen = ref(false)
const libraryBusy = ref(false)
const libraryError = ref('')
const libraryInfo = ref('')
// The updater Update object owns private Tauri Resource fields and must not be
// wrapped in Vue's reactive proxy, otherwise `download`/`install` throw
// "Cannot read private member from an object whose class did not declare it".
const updateHandle = shallowRef<Update>()
const updateDialogOpen = ref(false)
const updateBusy = ref(false)
const updateError = ref('')
const updateStatus = ref('')
const updateProgress = ref<number>()
const updateNotice = ref('')
const appVersion = ref('')
const versionLoaded = ref(false)
const versionLoading = ref(false)

function openRollFromRelation(rollId: number) {
  const query: Record<string, string> = { roll: String(rollId) }
  if (route.name === 'cameras' && route.query.camera) {
    query.from = 'camera'
    query.camera = String(route.query.camera)
  } else if (route.name === 'films' && route.query.film) {
    query.from = 'film'
    query.film = String(route.query.film)
  }
  void router.push({ name: 'rolls', query })
}

function openAlbumFromRelation(albumId: number) {
  const query: Record<string, string> = { album: String(albumId) }
  if (route.name === 'cameras' && route.query.camera) {
    query.from = 'camera'
    query.camera = String(route.query.camera)
  }
  void router.push({ name: 'albums', query })
}

async function loadAppVersion() {
  if (versionLoaded.value || versionLoading.value) return
  versionLoading.value = true
  try {
    appVersion.value = await getVersion()
  } catch {
    appVersion.value = ''
  } finally {
    versionLoaded.value = true
    versionLoading.value = false
  }
}

const syncOnly = ref(false)
function openSettings(sync = false) {
  syncOnly.value = sync
  settingsDialogOpen.value = true
  void loadAppVersion()
}

async function refreshLibraryStatus() {
  try {
    libraryStatus.value = await invoke<LibraryStatus>('get_library_status')
  } catch (error) {
    libraryError.value = errorMessage(error, '无法读取图库设置')
  }
}

async function chooseLibraryPath() {
  const selected = await open({ directory: true, multiple: false, title: '选择 GoShootFilm 图库目录' })
  if (!selected || Array.isArray(selected)) return
  if (libraryStatus.value?.needsMigration
    && !confirm('将复制并校验现有图库后再切换位置。旧 AppData 图库会保留，是否继续？')) return
  libraryBusy.value = true
  libraryError.value = ''
  libraryInfo.value = ''
  try {
    const result = await invoke<LibraryMigrationResult>('set_library_path', { libraryPath: selected })
    await refreshLibraryStatus()
    window.dispatchEvent(new Event('goshootfilm:library-changed'))
    libraryInfo.value = result.migrated
      ? `迁移完成：已校验 ${result.fileCount} 个文件，共 ${result.totalBytes} 字节。旧图库仍保留。`
      : '图库位置已设置。'
  } catch (error) {
    libraryError.value = errorMessage(error, '设置图库位置失败')
  } finally {
    libraryBusy.value = false
  }
}

async function checkForUpdates(manual = false) {
  if (updateBusy.value) return
  updateBusy.value = true
  updateError.value = ''
  updateNotice.value = ''
  try {
    const update = await check({ timeout: 10_000 })
    if (!update) {
      if (manual) updateNotice.value = '当前已是最新版本。'
      return
    }
    updateHandle.value = update
    updateDialogOpen.value = true
  } catch (error) {
    const detail = errorMessage(error, '请检查网络连接后重试')
    const message = `检查更新失败：${detail}`
    if (manual) {
      updateError.value = message
      updateDialogOpen.value = true
    } else {
      updateNotice.value = message
    }
  } finally {
    updateBusy.value = false
  }
}

async function installUpdate() {
  const update = updateHandle.value
  if (!update) {
    await checkForUpdates(true)
    return
  }
  updateBusy.value = true
  updateError.value = ''
  updateProgress.value = 0
  updateStatus.value = '正在下载更新…'
  let downloaded = 0
  let total = 0
  try {
    await update.download(event => {
      if (event.event === 'Started') total = event.data.contentLength ?? 0
      if (event.event === 'Progress') downloaded += event.data.chunkLength
      if (total > 0) updateProgress.value = Math.min(100, Math.round(downloaded / total * 100))
      if (event.event === 'Finished') updateProgress.value = 100
    })
    updateStatus.value = '下载和验签完成。应用即将关闭并安装更新…'
    await update.install({ restartAfterInstall: true })
    await relaunch()
  } catch (error) {
    updateError.value = errorMessage(error, '更新下载、验签或安装失败')
    updateStatus.value = ''
  } finally {
    updateBusy.value = false
  }
}

async function deferUpdate() {
  if (updateBusy.value) return
  await updateHandle.value?.close()
  updateHandle.value = undefined
  updateDialogOpen.value = false
  updateError.value = ''
  updateStatus.value = ''
  updateProgress.value = undefined
}

onMounted(async () => {
  void refreshLibraryStatus()
  preview.value = (await getIdentifier()).endsWith('.preview')
  if (!preview.value) window.setTimeout(() => void checkForUpdates(false), 1200)
})
</script>

<template>
  <div class="app-shell">
    <AppTitleBar :preview="preview">
      <nav aria-label="主导航">
        <RouterLink to="/rolls"><Glyph name="film"/>拍摄卷</RouterLink>
        <RouterLink to="/albums"><Glyph name="albums"/>数码相册</RouterLink>
        <RouterLink to="/films"><Glyph name="stock"/>胶卷型号</RouterLink>
        <RouterLink to="/cameras"><Glyph name="camera"/>器材</RouterLink>
      </nav>
      <template #tools>
        <nav aria-label="工具">
          <RouterLink to="/overview" title="概览" aria-label="概览"><Glyph name="chart"/><span>概览</span></RouterLink>
          <button title="手机同步" aria-label="手机同步" @click="openSettings(true)"><Glyph name="phone"/></button>
          <button title="设置" aria-label="设置" @click="openSettings()"><Glyph name="settings"/></button>
        </nav>
      </template>
    </AppTitleBar>
    <div class="app-layout">
      <main class="main-content">
        <div v-if="libraryStatus && (!libraryStatus.available || libraryStatus.needsMigration)" class="library-banner" role="alert">
          <span>{{ libraryStatus.error || (libraryStatus.needsMigration ? '检测到 AppData 中的旧图库，请选择新图库位置完成安全迁移。' : '尚未设置图库位置；照片导入暂不可用。') }}</span>
          <button type="button" @click="openSettings()">处理</button>
        </div>
        <RouterView v-slot="{ Component }">
          <component :is="Component" @jump-to-roll="openRollFromRelation" @jump-to-album="openAlbumFromRelation" />
        </RouterView>
      </main>

      <div v-if="settingsDialogOpen" class="settings-overlay" @click.self="settingsDialogOpen = false">
        <section class="settings-dialog" role="dialog" aria-modal="true" aria-label="设置">
          <div class="settings-heading">
            <h2>{{ syncOnly ? '手机同步' : '设置' }}</h2>
            <button class="settings-close" type="button" aria-label="关闭设置" title="关闭" @click="settingsDialogOpen = false">×</button>
          </div>
          <section v-if="!syncOnly" class="settings-section">
            <h3>图库</h3>
            <p v-if="preview">体验版使用独立数据库。请为它选择空目录，避免与正式版共用图库。</p>
            <p v-else>正式图库与可再生预览存放</p>
            <div class="library-path">{{ libraryStatus?.libraryPath || '尚未选择' }}</div>
            <div v-if="libraryError" class="feedback-error" role="alert">{{ libraryError }}</div>
            <div v-if="libraryInfo" class="feedback-info" role="status">{{ libraryInfo }}</div>
            <div class="settings-actions">
              <button class="primary-btn settings-action-button" type="button" :disabled="libraryBusy" @click="chooseLibraryPath">
                {{ libraryBusy ? '正在复制并校验…' : '选择图库目录' }}
              </button>
            </div>
          </section>
          <MobileSyncSettings />
          <section v-if="!syncOnly && !preview" class="settings-section">
            <h3>软件更新</h3>
            <p>检查并安装 GoShootFilm 的最新版本</p>
            <div v-if="updateNotice" class="feedback-info" role="status">{{ updateNotice }}</div>
            <div class="settings-actions">
              <button class="secondary-btn settings-action-button" type="button" :disabled="updateBusy" @click="checkForUpdates(true)">
                {{ updateBusy ? '正在检查…' : '检查更新' }}
              </button>
            </div>
          </section>
          <section v-if="!syncOnly" class="settings-section">
            <h3>关于</h3>
            <div class="about-app">
              <strong>GoShootFilm</strong>
              <span>{{ versionLoading ? '正在读取版本…' : appVersion ? `版本 ${appVersion}` : '版本信息不可用' }}</span>
            </div>
          </section>
        </section>
      </div>
      <UpdateDialog
        :open="updateDialogOpen"
        :current-version="updateHandle?.currentVersion"
        :next-version="updateHandle?.version"
        :notes="updateHandle?.body"
        :progress="updateProgress"
        :status="updateStatus"
        :error="updateError"
        :busy="updateBusy"
        @install="installUpdate"
        @retry="installUpdate"
        @later="deferUpdate"
      />
    </div>
  </div>
</template>

<style scoped>
.app-shell {
  width: 100%;
  height: 100vh;
  min-width: 0;
  display: grid;
  grid-template-rows: clamp(50px, 5vw, 62px) minmax(0, 1fr);
  overflow: hidden;
}

.app-layout, .main-content { min-height: 0; height: 100%; }
.main-content { display: flex; flex-direction: column; overflow: auto; }
.main-content > :deep(.page), .main-content > :deep(.home-page) { padding: 24px; }
nav, nav > * { display: flex; align-items: center; }
nav { gap: clamp(4px, 1.5vw, 24px); }
nav + div + nav { font-size: 14px; gap: 2px; margin-right: 10px; }
nav > * {
  padding: 0 8px;
  height: 100%;
  gap: 8px;
  text-decoration: none;
  color: var(--app-text);
  background: transparent;
  border: 0;
  white-space: nowrap;
}
nav > :hover { background: var(--app-surface-hover); }
nav .router-link-active { color: var(--accent); box-shadow: inset 0 -3px; font-weight: 600; }
@media(max-width: 840px) {
  nav { font-size: 14px; gap: 4px; }
  nav span, nav:first-of-type svg { display: none; }
}
.library-banner {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;

  padding: 10px 12px;
  border: 1px solid #67552c;
  border-radius: 7px;
  background: #211d14;
  color: #e4cf94;
  font-size: 13px;
}

.settings-overlay {
  position: fixed;
  z-index: 1000;
  inset: 0;
  display: grid;
  place-items: center;
  padding: 20px;
  background: rgba(4, 7, 11, 0.76);
}

.settings-dialog {
  width: min(560px, 100%);
  max-height: calc(100vh - 40px);
  overflow-y: auto;
  padding: 20px;
  border: 1px solid #303846;
  border-radius: 10px;
  background: var(--app-surface);
}

.settings-heading,
.settings-actions {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}

.settings-heading h2 { margin: 0; }
.settings-dialog p { color: #9ca3af; font-size: 13px; }
.settings-section { margin-top: 18px; padding-top: 18px; border-top: 1px solid #2b3240; }
.settings-section h3 { margin: 0; font-size: 15px; }
.library-path { margin: 14px 0; padding: 10px; border-radius: 6px; background: #0f131a; overflow-wrap: anywhere; }
.settings-actions { justify-content: flex-end; margin-top: 16px; }

.settings-action-button {
  min-width: 132px;
  min-height: 38px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}

.settings-action-button:active:not(:disabled) {
  transform: translateY(1px);
}

.settings-action-button:disabled {
  box-shadow: none;
}

.settings-close {
  width: 32px;
  height: 32px;
  display: grid;
  place-items: center;
  border: 1px solid rgba(148, 163, 184, 0.2);
  border-radius: 8px;
  background: #111720;
  color: #aeb7c6;
  cursor: pointer;
  font-size: 20px;
  line-height: 1;
  transition: background 0.16s ease, border-color 0.16s ease, color 0.16s ease, transform 0.16s ease;
}

.settings-close:hover {
  border-color: rgba(155, 135, 245, 0.48);
  background: #202736;
  color: #ffffff;
}

.settings-close:active {
  transform: translateY(1px);
}

.about-app {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  margin-top: 12px;
  color: #aeb7c6;
  font-size: 13px;
}

.about-app strong {
  color: #f3f6fb;
  font-size: 14px;
}
</style>
