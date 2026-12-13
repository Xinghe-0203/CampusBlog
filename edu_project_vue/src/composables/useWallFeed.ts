import { computed, onScopeDispose, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { circleApi } from '@/api/circle'
import { useUserStore } from '@/stores/user'
import type { CirclePost } from '@/types'

export const feeds = [
  { key: 'recommended', label: '推荐' },
  { key: 'hot', label: '热门' },
  { key: 'following', label: '关注' }
] as const
type Feed = (typeof feeds)[number]['key']

export function parseTopic(value: unknown) {
  return typeof value === 'string' &&
    /^[1-9]\d*$/.test(value) &&
    Number.isSafeInteger(Number(value))
    ? Number(value)
    : undefined
}

export function useWallFeed() {
  const route = useRoute()
  const router = useRouter()
  const user = useUserStore()
  const feed = computed<Feed>(
    () => feeds.find((item) => item.key === route.query.feed)?.key ?? 'recommended'
  )
  const topicId = computed(() =>
    feed.value === 'following' ? undefined : parseTopic(route.query.topic)
  )
  const needsLogin = computed(() => feed.value === 'following' && !user.isLoggedIn)
  const entries = ref<CirclePost[]>([])
  const busy = ref(false)
  const failed = ref(false)
  const hasMore = ref(false)
  const pageSize = 8
  let page = 0
  let request: AbortController | undefined

  function select(next: Feed, topic = topicId.value) {
    const target = {
      path: '/',
      query: {
        feed: next === 'recommended' ? undefined : next,
        topic: next === 'following' || !topic ? undefined : String(topic)
      }
    }
    if (next === 'following' && !user.isLoggedIn) {
      return router.push({ name: 'Login', query: { redirect: router.resolve(target).fullPath } })
    }
    return router.push(target)
  }

  async function load() {
    if (busy.value || needsLogin.value || (page && !hasMore.value)) return
    const controller = new AbortController()
    request = controller
    failed.value = false
    busy.value = true
    const params = { pageNum: page + 1, pageSize }
    try {
      const { data } =
        feed.value === 'following'
          ? await circleApi.getFollowingFeed(params, controller.signal)
          : await circleApi.getRecommendFeed(
              { ...params, sort: feed.value === 'hot' ? 'hot' : 'latest', topicId: topicId.value },
              controller.signal
            )
      if (controller.signal.aborted) return
      const seen = new Set(entries.value.map((post) => post.id))
      for (const post of data) {
        if (!seen.has(post.id)) {
          entries.value.push(post)
          seen.add(post.id)
        }
      }
      hasMore.value = data.length === pageSize
      page = params.pageNum
    } catch {
      if (!controller.signal.aborted) failed.value = true
    } finally {
      if (!controller.signal.aborted) busy.value = false
    }
  }
  watch(
    [feed, topicId, () => user.sessionVersion, needsLogin],
    () => {
      request?.abort()
      entries.value = []
      page = 0
      busy.value = false
      failed.value = false
      hasMore.value = false
      void load()
    },
    { immediate: true }
  )
  onScopeDispose(() => request?.abort())
  return { feed, topicId, needsLogin, entries, busy, failed, hasMore, load, select }
}
