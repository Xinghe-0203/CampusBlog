<script setup lang="ts">
import { computed, ref, shallowRef, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { collectApi, type CollectedArticle } from '@/api/collect'
import { circleBookmarksApi } from '@/api/circleBookmarks'
import { requestErrorMessage } from '@/api/error'
import { pageNumber } from '@/composables/useCampusFeed'
import { useConfirm } from '@/composables/useConfirm'
import { useUserStore } from '@/stores/user'
import type { CirclePost } from '@/types'
import { formatRelativeTime, truncateText } from '@/utils'
import { toast } from '@/utils/toast'

type SavedItem = {
  id: number
  href: string
  title: string
  excerpt?: string
  author?: string
  date: string
}

function articleRow(article: CollectedArticle): SavedItem {
  return {
    id: article.postId,
    href: '/post/' + article.postId,
    title: article.title,
    excerpt: article.summary,
    author: article.authorNickname,
    date: formatRelativeTime(article.collectTime)
  }
}

function circleRow(post: CirclePost): SavedItem {
  const media = post.images?.length
    ? post.images.length + ' 张图片'
    : post.videos?.length
      ? '视频动态'
      : ''
  return {
    id: post.id,
    href: '/circle/' + post.id,
    title: post.content?.trim() || media || '转发的动态',
    excerpt: [post.content?.trim() && media, post.topicNames?.map((name) => '#' + name).join(' ')]
      .filter(Boolean)
      .join(' · '),
    author: post.userNickname || post.userUsername,
    date: formatRelativeTime(post.createTime) || post.timeAgo || ''
  }
}

const route = useRoute()
const router = useRouter()
const store = useUserStore()
const { confirm, ConfirmDialog } = useConfirm()
const circle = computed(() => route.query.tab === 'circle')
const page = computed(() => pageNumber(route.query.page))
const pageSize = 10
const total = ref(0)
const lastPage = computed(() => Math.max(1, Math.ceil(total.value / pageSize)))
const items = shallowRef<SavedItem[]>([])
const loading = ref(false)
const error = ref('')
const revision = ref(0)
const removing = ref<number | null>(null)
const grid = ref(false)
let active: AbortSignal | undefined

function location(isCircle: boolean, target = 1) {
  return {
    path: '/collections',
    query: { tab: isCircle ? 'circle' : undefined, page: target > 1 ? String(target) : undefined }
  }
}

// Never cache private lists across sessions. Aborting also stops a retry or a pending confirmation
// from writing its result into another tab, page or user's view.
watch(
  [() => store.sessionVersion, () => store.userId, () => store.isLoggedIn, circle, page, revision],
  async ([, , loggedIn, isCircle, pageNum], _, cleanup) => {
    const controller = new AbortController()
    const signal = controller.signal
    active = signal
    cleanup(() => controller.abort())
    items.value = []
    total.value = 0
    error.value = ''
    removing.value = null
    loading.value = loggedIn
    if (!loggedIn) return
    try {
      const result = isCircle
        ? await circleBookmarksApi.list(pageNum, pageSize, signal)
        : await collectApi.getMyCollections({ pageNum, pageSize }, signal)
      if (signal.aborted) return
      const { data } = result
      if (
        result.code !== 200 ||
        !Array.isArray(data?.records) ||
        !Number.isSafeInteger(data.total) ||
        data.total < 0
      ) {
        throw new Error('收藏列表格式错误')
      }
      total.value = data.total
      if (pageNum > lastPage.value) {
        await router.replace(location(isCircle, lastPage.value))
        return
      }
      items.value = data.records.map((item) =>
        'postId' in item ? articleRow(item) : circleRow(item)
      )
    } catch (reason) {
      if (!signal.aborted) error.value = requestErrorMessage(reason, '暂时无法加载收藏，请重试')
    } finally {
      if (!signal.aborted) loading.value = false
    }
  },
  { immediate: true }
)

async function remove(item: SavedItem) {
  const signal = active
  const version = store.sessionVersion
  const owner = store.userId
  const stale = () =>
    !signal ||
    signal.aborted ||
    !store.isLoggedIn ||
    store.userId !== owner ||
    store.sessionVersion !== version
  if (stale() || removing.value !== null) return
  removing.value = item.id
  try {
    const ok = await confirm(
      '确定要从我的收藏中移除这' + (circle.value ? '条动态' : '篇文章') + '吗？',
      '取消收藏'
    )
    if (!ok || stale()) return
    if (circle.value) {
      const result = await circleBookmarksApi.remove(item.id)
      if (result.code !== 200 || result.data !== false) throw new Error('取消收藏失败')
    } else {
      // Article removal still uses a toggle. Avoid re-adding an item already removed in another tab.
      const status = await collectApi.checkCollectStatus(item.id)
      if (stale()) return
      if (status.code !== 200 || typeof status.data?.collected !== 'boolean')
        throw new Error('无法读取收藏状态')
      if (status.data.collected) {
        const result = await collectApi.toggleCollect(item.id)
        if (result.code !== 200 || result.data?.action !== 'uncollect')
          throw new Error('取消收藏失败')
      }
    }
    if (stale()) return
    toast.success('已取消收藏')
    // Re-read to close page gaps, including when removing the last row on the last page.
    if (items.value.length === 1 && page.value > 1)
      await router.replace(location(circle.value, page.value - 1))
    else revision.value++
  } catch (reason) {
    if (!stale()) toast.error(requestErrorMessage(reason, '未能取消收藏，请刷新后重试'))
  } finally {
    if (!stale()) removing.value = null
  }
}
</script>

<template>
  <section class="collections-page" aria-labelledby="collections-title">
    <header class="shelf-header">
      <button class="back-btn" @click="router.back()">
        <svg
          width="16"
          height="16"
          viewBox="0 0 24 24"
          fill="none"
          stroke="currentColor"
          stroke-width="2"
          aria-hidden="true"
        >
          <path d="m15 18-6-6 6-6" />
        </svg>
        返回
      </button>
      <div class="heading">
        <h1 id="collections-title">我的收藏</h1>
        <span class="privacy" v-if="circle">
          <svg
            width="14"
            height="14"
            viewBox="0 0 24 24"
            fill="none"
            stroke="currentColor"
            stroke-width="1.8"
            aria-hidden="true"
          >
            <rect x="5" y="10" width="14" height="11" rx="3" />
            <path d="M8 10V7a4 4 0 1 1 8 0v3m-4 4v3" />
          </svg>
          仅自己可见
        </span>
      </div>
    </header>
    <div class="shelf-tools">
      <div class="switch" role="group" aria-label="收藏类型">
        <button :aria-pressed="!circle" @click="circle && router.push(location(false))">
          文章
        </button>
        <button :aria-pressed="circle" @click="!circle && router.push(location(true))">
          校园圈
        </button>
      </div>
      <div class="switch modes" role="group" aria-label="显示方式">
        <button :aria-pressed="!grid" aria-label="列表视图" title="列表视图" @click="grid = false">
          <svg
            width="18"
            height="18"
            viewBox="0 0 24 24"
            fill="none"
            stroke="currentColor"
            stroke-width="2"
            aria-hidden="true"
          >
            <path d="M3 6h2m3 0h13M3 12h2m3 0h13M3 18h2m3 0h13" />
          </svg>
        </button>
        <button :aria-pressed="grid" aria-label="网格视图" title="网格视图" @click="grid = true">
          <svg
            width="18"
            height="18"
            viewBox="0 0 24 24"
            fill="none"
            stroke="currentColor"
            stroke-width="2"
            aria-hidden="true"
          >
            <rect
              v-for="(x, i) in [3, 14, 3, 14]"
              :key="i"
              :x="x"
              :y="i < 2 ? 3 : 14"
              width="7"
              height="7"
              rx="1.5"
            />
          </svg>
        </button>
      </div>
    </div>
    <div v-if="!store.isLoggedIn" class="shelf-state">
      <p>登录后查看我的收藏</p>
      <router-link
        class="btn btn-primary"
        :to="{ path: '/login', query: { redirect: route.fullPath } }"
        >登录</router-link
      >
    </div>
    <div v-else-if="loading" class="shelf-state" role="status">正在加载收藏…</div>
    <div v-else-if="error" class="shelf-state" role="alert">
      <p>{{ error }}</p>
      <button class="btn btn-primary" @click="revision++">重试</button>
    </div>
    <div v-else-if="!items.length" class="shelf-state">
      <p>{{ circle ? '还没有收藏动态' : '还没有收藏文章' }}</p>
      <router-link :to="circle ? '/circle' : '/?view=articles'" class="btn btn-primary">{{
        circle ? '逛逛校园圈' : '发现文章'
      }}</router-link>
    </div>
    <template v-else>
      <p role="status" class="count">{{ total }} {{ circle ? '条动态' : '篇文章' }}</p>
      <div class="collection-list" :class="{ grid }">
        <article v-for="item in items" :key="item.href" class="collection-card">
          <router-link :to="item.href">
            <h2>{{ truncateText(item.title, 150) }}</h2>
            <p v-if="item.excerpt">{{ truncateText(item.excerpt, 120) }}</p>
          </router-link>
          <footer>
            <div class="byline">
              <span v-if="item.author">{{ item.author }}</span>
              <span v-if="item.date">{{ circle ? '发布于' : '收藏于' }} {{ item.date }}</span>
            </div>
            <button class="remove-btn" :disabled="removing !== null" @click="remove(item)">
              取消收藏
            </button>
          </footer>
        </article>
      </div>
      <nav v-if="lastPage > 1" aria-label="收藏分页">
        <button
          :disabled="page === 1 || removing !== null"
          @click="router.push(location(circle, page - 1))"
        >
          上一页
        </button>
        <span>{{ page }} / {{ lastPage }}</span>
        <button
          :disabled="page >= lastPage || removing !== null"
          @click="router.push(location(circle, page + 1))"
        >
          下一页
        </button>
      </nav>
    </template>
    <ConfirmDialog v-if="removing !== null" />
  </section>
</template>
<style scoped>
.collections-page {
  width: var(--campus-width);
  max-width: 960px;
  margin: 0 auto;
  padding: 10px 0 60px;
  color: var(--text-primary);
}

.heading,
.shelf-tools,
.privacy,
.back-btn,
.byline,
footer,
nav {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
}

.heading {
  gap: 16px;
  margin: 8px 0 22px;
}
h1 {
  font-size: clamp(1.75rem, 4vw, 2.25rem);
  letter-spacing: -0.04em;
  margin: 0;
}
.privacy,
.count,
.byline,
.back-btn,
nav {
  font-size: 0.84rem;
  color: var(--text-secondary);
}
.privacy,
.back-btn {
  gap: 5px;
}
.back-btn,
.remove-btn,
nav button,
.switch button {
  border: 0;
  background: transparent;
  cursor: pointer;
  min-height: 38px;
  font: inherit;
  color: var(--text-secondary);
  border-radius: 999px;
}

.back-btn,
.remove-btn {
  font-size: 0.875rem;
}
.back-btn:hover,
nav button:enabled:hover {
  color: var(--primary);
}
.shelf-tools,
footer {
  justify-content: space-between;
}
.switch,
nav button {
  display: inline-flex;
  background: var(--journal-glass, var(--surface));
  box-shadow: var(--journal-shadow);
  border: 1px solid var(--journal-edge);
  border-radius: 999px;
  padding: 4px;
}
.switch button,
nav button {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  padding-inline: 18px;
  font-size: 0.9rem;
  font-weight: 600;
}
.modes button {
  padding-inline: 10px;
}
.switch button[aria-pressed='true'] {
  background: var(--text-primary);
  color: var(--surface);
}

.count {
  padding: 20px 4px 10px;
  margin: 0;
}
.collection-list {
  display: grid;
  gap: 12px;
  grid-template-columns: minmax(0, 1fr);
}
.collection-list.grid {
  grid-template-columns: repeat(auto-fit, minmax(min(100%, 340px), 1fr));
}
.collection-card,
.shelf-state {
  padding: clamp(18px, 3.5vw, 26px);
  border-radius: var(--campus-radius, 28px);
  background: var(--journal-paper, var(--surface));
  border: 1px solid var(--journal-edge);
  box-shadow: var(--journal-shadow);
  overflow-wrap: anywhere;
}
.collection-card {
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding-bottom: 12px;
}
.collection-card a {
  color: inherit;
  text-decoration: none;
  flex: 1;
}
.collection-card a:hover h2 {
  color: var(--primary);
}
.collection-card h2,
.collection-card p {
  display: -webkit-box;
  -webkit-box-orient: vertical;
  overflow: hidden;
  margin: 0;
  font-weight: 600;
  line-height: 1.6;
  font-size: 1.05rem;
  -webkit-line-clamp: 3;
}
.collection-card p {
  font-weight: 400;
  font-size: 0.925rem;
  color: var(--text-secondary);
  margin-top: 6px;
  -webkit-line-clamp: 2;
}
.byline {
  min-width: 0;
  flex: 1 1 8rem;
  gap: 3px 12px;
}
.byline span:first-child {
  max-width: 100%;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.remove-btn:enabled:hover {
  color: var(--error);
}
button:disabled {
  opacity: 0.55;
  cursor: default;
}
.shelf-state {
  margin-top: 28px;
  text-align: center;
  padding-block: 64px;
}
.shelf-state p {
  margin-bottom: 16px;
}
nav {
  justify-content: center;
  margin-top: 24px;
  gap: 16px;
  font-variant-numeric: tabular-nums;
}
@media (max-width: 380px) {
  .switch button,
  nav button {
    padding-inline: 12px;
  }
  .modes button {
    padding-inline: 9px;
  }
}
</style>
