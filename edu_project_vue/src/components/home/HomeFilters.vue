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
  gap: 2px;
  background: var(--journal-tint);
  border: 1px solid var(--journal-edge);
  box-shadow: var(--journal-shadow);
  border-radius: 32px;
  padding: 3px;
  backdrop-filter: var(--campus-filter);
  -webkit-backdrop-filter: var(--campus-filter);
}
button {
  font-size: 14px;
  padding: 5px clamp(12px, 2.2vw, 21px);
  min-height: 34px;
  color: var(--text-secondary);
  border-radius: 22px;
  white-space: nowrap;
}
button:hover {
  color: var(--text-primary);
}
button[aria-pressed='true'] {
  background: var(--surface);
  color: var(--text-primary);
  box-shadow: 0 1px 4px rgb(25 49 70 / 12%);
  font-weight: 650;
}
</style>
