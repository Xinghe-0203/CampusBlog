<script setup lang="ts">
import { computed } from 'vue'
import { useProvidedBookmarks } from '@/composables/useCircleBookmarks'
const props = defineProps<{ postId: number; compact?: boolean }>()
const bookmarks = useProvidedBookmarks()
const state = computed(() => bookmarks.status(props.postId))
const pressed = computed(() => state.value === 'saved' || state.value === 'removing')
const busy = computed(() => ['loading', 'saving', 'removing'].includes(state.value))
const label = computed(() =>
  state.value === 'error' ? '重新读取收藏状态' : pressed.value ? '取消收藏' : '收藏动态'
)
</script>
<template>
  <button
    type="button"
    class="bookmark"
    :title="label"
    :aria-label="label"
    :aria-pressed="pressed"
    :aria-busy="busy"
    :disabled="busy"
    @click="bookmarks.toggle(postId)"
  >
    <svg
      viewBox="0 0 24 24"
      width="18"
      height="18"
      aria-hidden="true"
      :fill="pressed ? 'currentColor' : 'none'"
      stroke="currentColor"
      stroke-width="1.8"
      stroke-linejoin="round"
    >
      <path v-if="state === 'error'" d="M12 3a9 9 0 1 0 9 9 M12 3l-4 4 M12 3 8 0" />
      <path v-else d="M6 3h12a1 1 0 0 1 1 1v17l-7-4.5L5 21V4a1 1 0 0 1 1-1Z" />
    </svg>
    <span v-if="!compact">{{ state === 'error' ? '重试' : pressed ? '已收藏' : '收藏' }}</span>
  </button>
</template>
<style scoped>
.bookmark {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  min-width: 36px;
  min-height: 36px;
  white-space: nowrap;
}
.bookmark[aria-pressed='true'] {
  color: var(--wall-ink, var(--primary));
}
.bookmark:disabled {
  opacity: 0.6;
  cursor: wait;
}
</style>
