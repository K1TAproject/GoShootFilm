<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { invoke } from '@tauri-apps/api/core'
import PageHeader from '../components/PageHeader.vue'
import StatCard from '../components/StatCard.vue'
import type { DashboardStats } from '../types'
import { errorMessage as formatError } from '../utils/errors'

const stats = ref<DashboardStats | null>(null)
const isLoading = ref(false)
const visibleError = ref('')

const filmProgress = computed(() => {
  if (!stats.value?.filmCount) return 0
  return Math.round((stats.value.shotFilmCount / stats.value.filmCount) * 100)
})

async function fetchDashboard() {
  isLoading.value = true
  visibleError.value = ''
  try {
    stats.value = await invoke<DashboardStats>('get_dashboard_stats')
  } catch (error) {
    visibleError.value = formatError(error, '无法读取首页统计')
  } finally {
    isLoading.value = false
  }
}

onMounted(fetchDashboard)
</script>

<template>
  <section class="home-page">
    <PageHeader title="概览" />

    <div v-if="visibleError" class="feedback-error" role="alert">{{ visibleError }}</div>
    <div v-else-if="isLoading" class="feedback-info">正在汇总档案…</div>

    <template v-if="stats">
      <div class="stats-grid">
        <RouterLink to="/cameras"><StatCard label="器材总数" :value="stats.equipmentCount" hint="机身、镜头与其他器材" /></RouterLink>
        <RouterLink to="/rolls"><StatCard label="已拍摄卷数" :value="stats.rollCount" hint="全部拍摄卷" /></RouterLink>
        <RouterLink to="/albums"><StatCard label="数码相册" :value="stats.digitalAlbumCount" hint="用户创建的相册" /></RouterLink>
        <StatCard label="已归档照片" :value="stats.archivedPhotoCount" hint="胶片与数码照片记录" />
      </div>

      <section class="dashboard-panel progress-panel">
        <div class="panel-heading">
          <div>
            <span>胶卷拍摄进度</span>
            <strong>{{ stats.shotFilmCount }} / {{ stats.filmCount }} 种</strong>
          </div>
          <RouterLink to="/films">胶卷型号　{{ filmProgress }}% ›</RouterLink>
        </div>
        <div class="progress-track" role="progressbar" :aria-valuenow="filmProgress" aria-valuemin="0" aria-valuemax="100">
          <span :style="{ width: `${filmProgress}%` }"></span>
        </div>

      </section>

      <section class="dashboard-panel">
        <div class="panel-heading">
          <div>
            <span>全部相机机身</span>
            <strong>机身概览</strong>
          </div>
          <RouterLink to="/cameras">管理器材</RouterLink>
        </div>
        <div v-if="stats.cameras.length" class="camera-list">
          <RouterLink v-for="camera in stats.cameras" :key="camera.id" :to="{name: 'cameras', query: {camera: camera.id}}" class="camera-list-item">
            <div>
              <strong>{{ camera.brand }} {{ camera.model }}</strong>
              <span>{{ camera.cameraType === 'digital' ? (camera.sensorFormat || '未记录 CMOS 规格') : `${camera.format || '135'} 画幅` }}</span>
            </div>
            <small>{{ camera.status === 'active' ? '在用' : '闲置' }}</small>
          </RouterLink>
        </div>
        <div v-else class="empty-state">还没有相机机身，前往器材页添加第一台设备。</div>
      </section>
    </template>
  </section>
</template>

<style scoped>
.home-page {
  display: flex;
  flex-direction: column;
  gap: 24px;
}

.stats-grid {
  display: grid;
  gap: 14px;
}

.stats-grid {
  grid-template-columns: repeat(4, minmax(0, 1fr));
}

.dashboard-panel {
  border: 1px solid #27303c;
  border-radius: 12px;
  background: #141920;
  padding: 20px;
}

.panel-heading {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
}

.panel-heading span,
.progress-panel p {
  color: #8f9bad;
  font-size: 12px;
}

.panel-heading strong {
  display: block;
  margin-top: 5px;
  color: #f1f5f9;
  font-size: 18px;
}

.panel-heading b {
  color: #d6dde7;
  font-size: 22px;
}

.panel-heading a {
  color: #aebbc9;
  font-size: 13px;
  text-decoration: none;
}

.progress-track {
  height: 9px;
  overflow: hidden;
  margin-top: 18px;
  border-radius: 999px;
  background: #242c37;
}

.progress-track span {
  display: block;
  height: 100%;
  border-radius: inherit;
  background: var(--accent);
}

.progress-panel p { margin: 10px 0 0; }

.camera-list {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(210px, 1fr));
  gap: 10px;
  margin-top: 16px;
}

.camera-list-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  border: 1px solid #262e39;
  border-radius: 9px;
  background: #10151c;
  padding: 13px;
  color: inherit;
  text-decoration: none;
}

.camera-list-item strong { display: block; color: #e5e7eb; font-size: 14px; }
.camera-list-item span { display: block; margin-top: 5px; color: #7f8a99; font-size: 12px; }
.camera-list-item small { color: #a9b5c3; }

.empty-state { margin-top: 16px; color: #8f9bad; font-size: 13px; }

@media (max-width: 900px) {
  .stats-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
}

@media (max-width: 520px) {
  .stats-grid { grid-template-columns: 1fr; }
}
</style>
