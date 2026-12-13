<script setup lang="ts">
import { ref } from 'vue'
import { useRouter } from 'vue-router'

const emit = defineEmits<{ submitted: [] }>()
const router = useRouter()
const search = ref('')
const input = ref<HTMLInputElement>()
const composing = ref(false)
function submit() {
  const q = search.value.trim()
  if (composing.value || !q) return
  void router.push({ path: '/search', query: { q } })
  search.value = ''
  input.value?.blur()
  emit('submitted')
}
</script>

<template>
  <form role="search" @submit.prevent="submit">
    <input
      ref="input"
      v-model="search"
      type="search"
      placeholder="搜索文章"
      aria-label="搜索文章"
      @compositionstart="composing = true"
      @compositionend="composing = false"
    />
    <button aria-label="搜索" type="submit">
      <svg
        width="17"
        height="17"
        viewBox="0 0 24 24"
        fill="none"
        stroke="currentColor"
        stroke-width="2"
        aria-hidden="true"
      >
        <circle cx="10" cy="10" r="7" />
        <path d="m15 15 6 6" />
      </svg>
    </button>
  </form>
</template>

<style scoped>
form {
  display: flex;
  align-items: center;
  min-width: 0;
  background: var(--campus-inset);
  border-radius: 24px;
}
form:focus-within {
  outline: 2px solid var(--accent);
}
input {
  flex: 1;
  padding: 8px 0 8px 16px;
  min-width: 0;
  width: 100%;
  color: var(--text-primary);
  background: none;
  border: 0;
  font-size: 16px;
  outline: none;
}
input::placeholder {
  color: var(--text-muted);
}
button {
  display: grid;
  place-items: center;
  min-width: 40px;
  min-height: 40px;
  color: var(--text-secondary);
  border-radius: 50%;
}
</style>
