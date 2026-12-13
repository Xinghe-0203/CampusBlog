<script setup lang="ts">
import { campusDefaults, type CampusAppearance } from '@/composables/useCampusAppearance'
import { useThemeStore } from '@/stores/theme'

defineProps<{ appearance: CampusAppearance }>()
const emit = defineEmits<{ change: [value: Partial<CampusAppearance>] }>()
const theme = useThemeStore()
const modes = [
  { key: 'light', label: '浅色' },
  { key: 'dark', label: '深色' },
  { key: 'system', label: '跟随系统' }
] as const
const sliders = [
  { key: 'radius', label: '界面圆角', min: 8, max: 36 },
  { key: 'blur', label: '导航模糊', min: 8, max: 36 },
  { key: 'fontSize', label: '正文字号', min: 15, max: 24 }
] as const
function resetAppearance() {
  theme.setTheme('light')
  emit('change', campusDefaults)
}
</script>

<template>
  <section class="appearance" aria-label="显示偏好">
    <div class="modes" role="group" aria-label="主题">
      <button
        v-for="mode in modes"
        :key="mode.key"
        :aria-pressed="theme.theme === mode.key"
        @click="theme.setTheme(mode.key)"
      >
        {{ mode.label }}
      </button>
    </div>
    <label
      >玻璃质感
      <input
        type="checkbox"
        :checked="appearance.glass"
        @change="emit('change', { glass: !appearance.glass })"
      />
    </label>
    <label v-for="s in sliders" :key="s.key">
      {{ s.label }}
      <input
        type="range"
        :min="s.min"
        :max="s.max"
        :aria-label="s.label"
        :disabled="s.key === 'blur' && !appearance.glass"
        :value="appearance[s.key]"
        @input="emit('change', { [s.key]: ($event.target as HTMLInputElement).valueAsNumber })"
      />
      <output>{{ appearance[s.key] }} px</output>
    </label>
    <label
      >文章封面
      <input
        type="checkbox"
        :checked="appearance.showCover"
        @change="emit('change', { showCover: !appearance.showCover })"
      />
    </label>
    <p>仅在本浏览器生效。系统要求减少透明度时，导航会自动使用实色。</p>
    <button class="reset" @click="resetAppearance">恢复默认</button>
  </section>
</template>

<style scoped>
.appearance {
  display: grid;
  gap: 8px;
  font-size: 15px;
}
.modes {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  padding: 4px;
  background: var(--bg-tertiary);
  border-radius: 16px;
}
button {
  min-height: 38px;
  color: var(--text-secondary);
  border-radius: 12px;
  font-weight: 500;
  font-size: 14px;
}
button[aria-pressed='true'] {
  background: var(--surface);
  color: var(--text-primary);
  box-shadow: var(--shadow-xs);
}
label {
  display: flex;
  align-items: center;
  gap: 10px;
  min-height: 42px;
}
input {
  accent-color: var(--accent);
  cursor: pointer;
}
input[type='checkbox'] {
  width: 19px;
  height: 19px;
  margin-left: auto;
}
input[type='range'] {
  flex: 1;
  min-width: 0;
}
output {
  min-width: 44px;
  font-variant-numeric: tabular-nums;
  text-align: right;
  color: var(--text-secondary);
}
p {
  font-size: 13px;
  line-height: 1.65;
  color: var(--text-secondary);
}
.reset {
  justify-self: start;
  color: var(--accent);
}
</style>
