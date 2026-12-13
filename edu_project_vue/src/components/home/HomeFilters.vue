<script setup lang="ts">
defineProps<{ filters: { label: string; value: string }[]; currentFilter: string }>()
defineEmits<{ update: [value: string] }>()
</script>
<template>
  <div role="group" aria-label="文章排序">
    <button
      v-for="f in filters"
      :key="f.value"
      :aria-pressed="currentFilter === f.value"
      @click="$emit('update', f.value)"
    >
      {{ f.label }}
    </button>
  </div>
</template>
<style scoped>
div {
  display: flex;
  gap: 3px;
  background: var(--campus-inset);
  border-radius: 30px;
  padding: 4px;
}
button {
  font-size: 14px;
  padding: 7px clamp(10px, 1.6vw, 19px);
  min-height: 36px;
  color: var(--text-secondary);
  border-radius: 22px;
  white-space: nowrap;
}
button[aria-pressed='true'] {
  background: var(--surface);
  color: var(--text-primary);
  box-shadow: var(--shadow-xs);
  font-weight: 650;
}
</style>
