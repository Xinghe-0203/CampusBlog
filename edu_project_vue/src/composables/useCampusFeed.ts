import { computed, ref, watch, onScopeDispose } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { postApi } from '@/api/post'
import { DEFAULT_PAGE_SIZE } from '@/constants'
import type { Post } from '@/types'

export const filters = [
  { label: '最新', value: 'latest' },
  { label: '最热', value: 'hot' },
  { label: '精华', value: 'essence' }
]

export function pageNumber(value: unknown) {
  if (typeof value !== 'string' || !/^[1-9]\d*$/.test(value)) return 1
  const page = Number(value)
  return Number.isSafeInteger(page) && page <= 2147483647 ? page : 1
}

export function useCampusFeed() {
  const route = useRoute()
  const router = useRouter()
  const posts = ref<Post[]>([])
  const loading = ref(true)
  const error = ref(false)
  const totalPages = ref(1)
  const page = computed(() => pageNumber(route.query.page))
  const sort = computed(() => filters.find((f) => f.value === route.query.sort)?.value || 'latest')
  const displayedPages = computed(() => {
    const start = Math.max(1, Math.min(page.value - 2, totalPages.value - 4))
    return Array.from({ length: Math.min(5, totalPages.value) }, (_, i) => start + i)
  })

  function navigate(target: number, filter = sort.value, replace = false) {
    const query = {
      ...route.query,
      page: target === 1 ? undefined : String(target),
      sort: filter === 'latest' ? undefined : filter
    }
    return replace ? router.replace({ query }) : router.push({ query })
  }

  let epoch = 0
  async function load() {
    const request = ++epoch
    error.value = false
    loading.value = true
    try {
      const { data } = await postApi.getPostList({
        pageNum: page.value,
        pageSize: DEFAULT_PAGE_SIZE,
        sort: sort.value
      })
      if (request !== epoch) return
      totalPages.value = Math.max(1, data.pages || 1)
      if (page.value > totalPages.value) {
        await navigate(totalPages.value, sort.value, true)
        return
      }
      posts.value = data.records
    } catch {
      if (request === epoch) error.value = true
    } finally {
      if (request === epoch) loading.value = false
    }
  }
  watch([page, sort], load, { immediate: true })
  onScopeDispose(() => {
    epoch++
  })
  return { posts, page, sort, loading, error, totalPages, displayedPages, navigate, load }
}
