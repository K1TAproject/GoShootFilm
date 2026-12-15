<script setup lang="ts">
import { ref } from 'vue'
import { invoke } from '@tauri-apps/api/core'
import type { EquipmentItem } from '../types'
import { errorMessage } from '../utils/errors'

const props = defineProps<{
  viewing: EquipmentItem | null
  adding: EquipmentItem['category'] | null
}>()

const emit = defineEmits<{
  refresh: [id?: number]
  cancel: []
}>()

const editing = defineModel<boolean>('editing', { required: true })
const busy = defineModel<boolean>('busy', { required: true })
const error = ref('')
const brand = ref('')
const model = ref('')
const subtype = ref('')
const mount = ref('')
const status = ref<'active' | 'inactive'>('active')
const purchaseDate = ref('')
const note = ref('')

function startEdit(item: EquipmentItem) {
  editing.value = true
  error.value = ''
  brand.value = item.brand
  model.value = item.model
  subtype.value = item.subtype || ''
  mount.value = item.mount || ''
  status.value = item.status
  purchaseDate.value = item.purchaseDate || ''
  note.value = item.note || ''
}

function closeForm() {
  error.value = ''
  editing.value = false
  if (props.adding) emit('cancel')
}

async function save() {
  const category = props.viewing?.category || props.adding
  if (!category || !brand.value.trim() || !model.value.trim()) {
    error.value = '请填写器材品牌和型号'
    return
  }
  if (category === 'lens' && !mount.value.trim()) {
    error.value = '请填写镜头卡口'
    return
  }
  if (category === 'other' && !subtype.value.trim()) {
    error.value = '请填写其他器材的具体类型'
    return
  }
  busy.value = true
  try {
    const payload = {
      category,
      subtype: category === 'other' ? subtype.value : null,
      brand: brand.value,
      model: model.value,
      mount: category === 'lens' ? mount.value : null,
      status: status.value,
      purchaseDate: purchaseDate.value || null,
      note: note.value || null,
    }
    let id = props.viewing?.id
    if (id) {
      await invoke('update_equipment_item', { id, ...payload })
    } else {
      id = await invoke<number>('add_equipment_item', payload)
    }
    editing.value = false
    emit('refresh', id)
  } catch (cause) {
    error.value = errorMessage(cause, editing.value ? '更新器材失败' : '新增器材失败')
  } finally {
    busy.value = false
  }
}

async function remove(item: EquipmentItem) {
  if (!confirm(`确定删除 ${item.brand} ${item.model} 的器材档案吗？不会影响拍摄卷、相册或图片文件。`)) return
  busy.value = true
  try {
    await invoke('delete_equipment_item', { id: item.id })
    editing.value = false
    emit('refresh')
  } catch (cause) {
    error.value = errorMessage(cause, '删除器材失败')
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <div class="stack">
    <div v-if="error" class="feedback-error" role="alert">{{ error }}</div>
    <template v-if="viewing && !editing">
      <header class="row wrap">
        <h1 class="grow">{{ viewing.brand }} {{ viewing.model }}</h1>
        <button class="secondary-btn" :disabled="busy" @click="startEdit(viewing)">编辑</button>
        <button class="danger-btn" :disabled="busy" @click="remove(viewing)">删除</button>
      </header>
      <section class="detail-panel">
        <dl>
          <template v-if="viewing.category === 'lens'">
            <dt>卡口</dt><dd>{{ viewing.mount || '未填写' }}</dd>
          </template>
          <template v-else>
            <dt>器材类型</dt><dd>{{ viewing.subtype || '未填写' }}</dd>
          </template>
          <dt>状态</dt><dd>{{ viewing.status === 'active' ? '在用' : '闲置' }}</dd>
          <dt>购入日期</dt><dd>{{ viewing.purchaseDate || '未填写' }}</dd>
          <dt>备注</dt><dd class="detail-note">{{ viewing.note || '暂无备注' }}</dd>
        </dl>
      </section>
    </template>
    <template v-else>
      <h1>{{ editing ? '编辑' : '新增' }}{{ (viewing?.category || adding) === 'lens' ? '镜头' : '其他器材' }}</h1>
      <div class="form-panel">
        <label><span>品牌 *</span><input v-model="brand" /></label>
        <label><span>型号 *</span><input v-model="model" /></label>
        <label v-if="(viewing?.category || adding) === 'lens'"><span>卡口 *</span><input v-model="mount" /></label>
        <label v-else><span>具体类型 *</span><input v-model="subtype" placeholder="闪光灯、扫描仪、三脚架" /></label>
        <label><span>状态</span><select v-model="status"><option value="active">在用</option><option value="inactive">闲置</option></select></label>
        <label><span>购入日期</span><input v-model="purchaseDate" type="date" /></label>
        <label class="wide"><span>备注</span><textarea v-model="note"></textarea></label>
        <div class="form-actions wide">
          <button class="primary-btn" type="button" :disabled="busy" @click="save">{{ busy ? '保存中…' : '保存' }}</button>
          <button class="secondary-btn" type="button" :disabled="busy" @click="closeForm">取消</button>
        </div>
      </div>
    </template>
  </div>
</template>

<style scoped>
h1 { overflow-wrap: anywhere; }
.detail-panel dl { display: grid; grid-template-columns: max-content minmax(0, 1fr); gap: 12px 20px; margin: 0; }
.detail-panel dt { color: var(--app-text-muted); }
.detail-panel dd { margin: 0; overflow-wrap: anywhere; }
.detail-note { white-space: pre-wrap; }
.wide { grid-column: 1 / -1; }
</style>
