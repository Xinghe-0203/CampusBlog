<template>
  <div class="search-page">
    <!-- Hero search area -->
    <section class="search-hero" :class="{ 'has-results': hasSearched }">
      <h1 class="search-title">搜索</h1>
      <p class="search-subtitle">发现文章、动态、标签和更多内容</p>
      <div class="search-input-wrap" @focusin="focused = true" @focusout="focusOut">
        <input
          v-model="searchQuery"
          type="text"
          placeholder="输入关键词..."
          class="search-field"
          @keydown.enter="submitFromKeyboard"
          maxlength="200"
          aria-label="搜索"
        />
        <button class="search-submit" @click="doSearch" aria-label="执行搜索">
          <svg
            width="20"
            height="20"
            viewBox="0 0 24 24"
            fill="none"
            stroke="currentColor"
            stroke-width="2"
            stroke-linecap="round"
            stroke-linejoin="round"
          >
            <circle cx="11" cy="11" r="8" />
            <line x1="21" y1="21" x2="16.65" y2="16.65" />
          </svg>
        </button>
        <transition name="dropdown">
          <div v-if="showSuggestions && suggestions.length > 0" class="suggestions-dropdown">
            <button
              v-for="(suggestion, index) in suggestions"
              :key="index"
              class="suggestion-item"
              @mousedown.prevent
              @click="selectSuggestion(suggestion)"
            >
              <span class="suggestion-text">{{ suggestion }}</span>
            </button>
          </div>
        </transition>
      </div>

      <!-- Filter pills -->
      <nav class="filter-row" role="tablist" aria-label="搜索类别筛选">
        <button
          v-for="filter in filters"
          :key="filter.value"
          role="tab"
          :aria-selected="activeFilter === filter.value"
          class="filter-pill"
          :class="{ active: activeFilter === filter.value }"
          @click="setFilter(filter.value)"
        >
          {{ filter.label }}
        </button>
      </nav>
    </section>

    <!-- Search history -->
    <section v-if="!hasSearched && searchHistory.length > 0" class="history-section">
      <div class="section-label">
        <span>搜索历史</span>
        <button class="clear-btn" @click="updateHistory([])">清除</button>
      </div>
      <div class="history-chips">
        <span v-for="item in searchHistory" :key="item" class="history-chip">
          <button type="button" @click="selectSuggestion(item)">{{ item }}</button>
          <button
            type="button"
            class="chip-x"
            @click="updateHistory(searchHistory.filter((text) => text !== item))"
            :aria-label="'删除搜索记录：' + item"
          >
            &times;
          </button>
        </span>
      </div>
    </section>

    <!-- Results area -->
    <section v-if="hasSearched" class="results-section">
      <!-- Error state -->
      <div v-if="error && !results.length" class="state-block state-error">
        <p class="state-text">{{ error }}</p>
        <button class="btn btn-primary btn-sm" @click="loadMore">重试</button>
      </div>

      <!-- Loading skeleton -->
      <div v-else-if="loading && results.length === 0" class="skeleton-list">
        <div v-for="i in 4" :key="i" class="skeleton-card">
          <div class="sk-line sk-w60"></div>
          <div class="sk-line sk-w90"></div>
          <div class="sk-line sk-w35"></div>
        </div>
      </div>

      <template v-else>
        <p v-if="notice" class="state-text" role="status">{{ notice }}</p>
        <!-- Result count -->
        <p v-if="results.length > 0" class="result-count">
          {{ activeFilter === 'all' || activeFilter === 'circles' ? '已显示' : '找到' }}
          <strong>{{ totalResults }}</strong> 个结果
        </p>

        <div v-if="results.length" :class="activeFilter === 'tags' ? 'tag-cloud' : 'result-stack'">
          <template v-for="item in results" :key="item.type + '-' + item.id">
            <router-link v-if="item.type === 'user'" :to="'/user/' + item.id" class="user-card">
              <img
                :src="item.avatar || defaultAvatar"
                class="user-avatar"
                @error="onAvatarError"
                alt=""
              />
              <div class="user-meta">
                <span class="user-display">{{ item.nickname || item.username }}</span>
                <span class="user-handle">@{{ item.username }}</span>
              </div>
            </router-link>
            <router-link
              v-else-if="item.type === 'post'"
              :to="'/post/' + item.id"
              class="post-card"
            >
              <span v-if="activeFilter === 'all'" class="card-type-label">文章</span>
              <h3 class="post-card-title">{{ item.title }}</h3>
              <p class="post-card-excerpt">{{ truncateText(item.summary, 160) }}</p>
              <div class="post-card-footer">
                <span class="post-card-author">{{
                  item.nickname || item.username || item.authorName
                }}</span>
                <span class="post-card-dot">&middot;</span>
                <span class="post-card-time">{{ formatRelativeTime(item.createTime) }}</span>
              </div>
            </router-link>
            <article v-else-if="item.type === 'circle'" class="circle-card">
              <router-link :to="'/circle/' + item.id">
                <div class="circle-card-head">
                  <img
                    :src="item.userAvatar || defaultAvatar"
                    class="circle-avatar"
                    @error="onAvatarError"
                    alt=""
                  />
                  <span class="circle-author">{{ item.userNickname || item.userUsername }}</span>
                  <span v-if="activeFilter === 'all'" class="card-type-label">校园动态</span>
                  <span class="circle-time">{{
                    item.timeAgo || formatRelativeTime(item.createTime)
                  }}</span>
                </div>
                <p class="circle-text">{{ truncateText(item.content, 200) }}</p>
                <div v-if="item.images?.length" class="circle-img-row">
                  <img
                    v-for="img in item.images.slice(0, 3)"
                    :key="img"
                    :src="img"
                    class="circle-thumb"
                    alt=""
                  />
                </div>
              </router-link>
              <div v-if="item.topicNames?.length" class="circle-topic-row">
                <template v-for="(topic, index) in item.topicNames" :key="topic">
                  <router-link
                    v-if="item.topicIds?.[index]"
                    :to="'/topic/' + item.topicIds[index]"
                    class="topic-tag"
                    >#{{ topic }}</router-link
                  >
                  <span v-else class="topic-tag">#{{ topic }}</span>
                </template>
              </div>
            </article>
            <router-link
              v-else-if="item.type === 'tag'"
              :to="'/tag/' + item.id"
              :class="activeFilter === 'all' ? 'tag-inline-card' : 'tag-chip'"
            >
              <span v-if="activeFilter === 'all'" class="card-type-label">标签</span>
              {{ item.name }}
            </router-link>
            <router-link v-else :to="'/topic/' + item.id" class="topic-card">
              <span v-if="activeFilter === 'all'" class="card-type-label">话题</span>
              <span class="topic-hash">#</span>
              <div class="topic-meta">
                <span class="topic-name">{{ item.name }}</span>
                <span v-if="item.description" class="topic-desc">{{ item.description }}</span>
              </div>
              <span class="topic-count">{{ item.postCount || 0 }} 动态</span>
            </router-link>
          </template>
        </div>
        <p v-if="error" class="state-text" role="alert">{{ error }}</p>
        <!-- Load more -->
        <div v-if="hasMore" class="load-more-row">
          <button class="btn btn-secondary" @click="loadMore" :disabled="loading">
            {{ loading ? '加载中...' : error ? '重试加载更多' : '加载更多' }}
          </button>
        </div>

        <!-- No more -->
        <p v-else-if="results.length > 0" class="state-end">
          {{ activeFilter === 'all' ? '切换分类可查看更多结果' : '已显示全部结果' }}
        </p>

        <!-- Empty -->
        <div v-else-if="!notice" class="state-block state-empty">
          <p class="state-empty-title">没有找到相关内容</p>
          <p class="state-empty-hint">试试换个关键词，或者切换搜索类别</p>
        </div>
      </template>
    </section>
  </div>
</template>

<script setup lang="ts">
import { computed, ref, watch, onScopeDispose } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { postApi } from '@/api/post'
import { formatRelativeTime, truncateText } from '@/utils'
import { safeGetItem, safeRemoveItem, safeSetItem } from '@/utils/crypto'
import { usePagedRequest } from '@/composables/usePagedRequest'
import { useUserStore } from '@/stores/user'
import { filters, searchPage, type SearchFilter } from './searchResults'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()
const searchQuery = ref('')
const activeFilter = ref<SearchFilter>('all')
const {
  rows: results,
  error,
  notice,
  loading,
  total: totalResults,
  hasMore,
  active: hasSearched,
  start,
  next: loadMore,
  reset
} = usePagedRequest(searchPage)
const defaultAvatar =
  'data:image/svg+xml,' +
  encodeURIComponent(
    '<svg xmlns="http://www.w3.org/2000/svg" width="48" height="48"><circle cx="24" cy="24" r="24" fill="#eee"/><circle cx="24" cy="17" r="8" fill="#aaa"/><path d="M9 40Q24 13 39 40" fill="#aaa"/></svg>'
  )
function onAvatarError(event: Event) {
  const image = event.target as HTMLImageElement
  if (image.src !== defaultAvatar) image.src = defaultAvatar
}

const historyKey = computed(() => 'edu_search_history:' + (userStore.userId ?? 'guest'))
const searchHistory = ref<string[]>([])
watch(
  historyKey,
  (key) => {
    try {
      const stored: unknown = JSON.parse(safeGetItem(key) ?? '[]')
      searchHistory.value = Array.isArray(stored)
        ? stored.filter((item): item is string => typeof item === 'string').slice(0, 10)
        : []
    } catch {
      searchHistory.value = []
    }
  },
  { immediate: true }
)

function updateHistory(items: string[]) {
  searchHistory.value = items.slice(0, 10)
  if (items.length) safeSetItem(historyKey.value, JSON.stringify(searchHistory.value))
  else safeRemoveItem(historyKey.value)
}

const suggestions = ref<string[]>([])
const focused = ref(false)
const showSuggestions = computed(() => focused.value && suggestions.value.length > 0)
let revision = 0
let timer: ReturnType<typeof setTimeout> | undefined

function focusOut(event: FocusEvent) {
  if (!(event.currentTarget as HTMLElement).contains(event.relatedTarget as Node | null)) {
    focused.value = false
  }
}

function clearSuggestions() {
  clearTimeout(timer)
  revision++
  suggestions.value = []
}

watch(
  [searchQuery, activeFilter, focused],
  ([value, filter, active]) => {
    clearSuggestions()
    const keyword = value.trim()
    if (!keyword || !active || !['posts', 'all'].includes(filter)) return
    const id = revision
    timer = setTimeout(async () => {
      try {
        const { data } = await postApi.searchSuggest(keyword)
        if (id === revision) suggestions.value = data ?? []
      } catch {
        // Suggestions never block an explicit search.
      }
    }, 300)
  },
  { flush: 'sync' }
)
onScopeDispose(clearSuggestions)

async function submit(keyword: string, filter: SearchFilter) {
  clearSuggestions()
  if (!keyword) return reset()
  const owner = historyKey.value
  if ((await start({ keyword, filter })) && owner === historyKey.value) {
    updateHistory([keyword, ...searchHistory.value.filter((item) => item !== keyword)])
  }
}

watch(
  [() => route.query.q, () => route.query.scope],
  ([q, scope]) => {
    const keyword = typeof q === 'string' ? q.trim().slice(0, 200) : ''
    activeFilter.value = filters.find((item) => item.value === scope)?.value ?? 'all'
    searchQuery.value = keyword
    void submit(keyword, activeFilter.value)
  },
  { immediate: true }
)

function doSearch() {
  const keyword = searchQuery.value.trim()
  const scope = activeFilter.value === 'all' ? undefined : activeFilter.value
  clearSuggestions()
  if (keyword === (route.query.q ?? '') && scope === route.query.scope)
    return submit(keyword, activeFilter.value)
  return router.push({ name: 'Search', query: { q: keyword || undefined, scope } })
}

function setFilter(filter: SearchFilter) {
  activeFilter.value = filter
  if (hasSearched.value) void doSearch()
}
function selectSuggestion(value: string) {
  searchQuery.value = value
  void doSearch()
}
function submitFromKeyboard(event: KeyboardEvent) {
  if (event.isComposing || event.keyCode === 229) return
  event.preventDefault()
  void doSearch()
}
</script>

<style scoped>
/* =====================================================
   Search Page — Typography-Forward Minimalist
   ===================================================== */

.search-page {
  max-width: 720px;
  margin: 0 auto;
  padding: var(--spacing-xl) var(--spacing-lg);
}

/* ---------- Hero ---------- */

.search-hero {
  text-align: center;
  padding: var(--spacing-3xl) 0 var(--spacing-xl);
  transition: padding var(--transition-slow);
}

.search-hero.has-results {
  padding: var(--spacing-lg) 0 var(--spacing-md);
}

.search-title {
  font-family: var(--font-display);
  font-size: var(--text-4xl);
  font-weight: var(--font-extrabold);
  color: var(--text-primary);
  letter-spacing: -0.03em;
  margin: 0 0 var(--spacing-2);
  line-height: var(--leading-tight);
}

.search-hero.has-results .search-title {
  font-size: var(--text-2xl);
  margin-bottom: var(--spacing-1);
}

.search-subtitle {
  font-size: var(--text-base);
  color: var(--text-muted);
  margin: 0 0 var(--spacing-xl);
  transition:
    opacity var(--transition),
    margin var(--transition-slow);
}

.search-hero.has-results .search-subtitle {
  opacity: 0;
  height: 0;
  margin: 0;
  overflow: hidden;
}

/* ---------- Search field ---------- */

.search-input-wrap {
  position: relative;
  max-width: 560px;
  margin: 0 auto var(--spacing-lg);
}

.search-field {
  width: 100%;
  padding: var(--spacing-4) var(--spacing-12) var(--spacing-4) var(--spacing-5);
  font-size: var(--text-lg);
  font-family: var(--font-sans);
  font-weight: var(--font-normal);
  color: var(--text-primary);
  background: var(--surface-solid);
  border: 2px solid var(--border-solid);
  border-radius: var(--radius-xl);
  outline: none;
  transition:
    border-color var(--transition),
    box-shadow var(--transition);
  line-height: var(--leading-normal);
}

.search-field::placeholder {
  color: var(--text-muted);
  font-weight: var(--font-normal);
}

.search-field:focus {
  border-color: var(--primary);
  box-shadow: 0 0 0 4px var(--primary-light);
}

.search-submit {
  position: absolute;
  right: 6px;
  top: 50%;
  transform: translateY(-50%);
  width: 44px;
  height: 44px;
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--primary);
  border: none;
  border-radius: var(--radius-lg);
  color: white;
  cursor: pointer;
  transition:
    background var(--transition),
    transform var(--transition);
}

.search-submit:hover {
  background: var(--primary-hover);
  transform: translateY(-50%) scale(1.04);
}

.search-submit:active {
  transform: translateY(-50%) scale(0.97);
}

/* Suggestions dropdown */
.suggestions-dropdown {
  position: absolute;
  top: calc(100% + 8px);
  left: 0;
  right: 0;
  z-index: var(--z-dropdown);
  background: var(--surface-solid);
  border: 1px solid var(--border-solid);
  border-radius: var(--radius-md);
  box-shadow: var(--shadow-lg);
  overflow: hidden;
  max-height: 260px;
  overflow-y: auto;
}

.suggestion-item {
  display: block;
  width: 100%;
  padding: var(--spacing-3) var(--spacing-5);
  font-size: var(--text-base);
  font-family: var(--font-sans);
  color: var(--text-primary);
  background: transparent;
  border: none;
  cursor: pointer;
  text-align: left;
  transition: background var(--transition-fast);
}

.suggestion-item:hover {
  background: var(--primary-light);
}

.dropdown-enter-active,
.dropdown-leave-active {
  transition:
    opacity var(--transition),
    transform var(--transition);
}

.dropdown-enter-from,
.dropdown-leave-to {
  opacity: 0;
  transform: translateY(-6px);
}

/* ---------- Filter pills ---------- */

.filter-row {
  display: flex;
  gap: var(--spacing-2);
  justify-content: center;
  flex-wrap: wrap;
}

.filter-pill {
  padding: var(--spacing-2) var(--spacing-4);
  font-size: var(--text-sm);
  font-family: var(--font-sans);
  font-weight: var(--font-medium);
  color: var(--text-secondary);
  background: transparent;
  border: 1.5px solid var(--border-solid);
  border-radius: var(--radius-full);
  cursor: pointer;
  transition: all var(--transition);
  line-height: 1;
}

.filter-pill:hover {
  border-color: var(--primary);
  color: var(--primary);
}

.filter-pill.active {
  background: var(--primary);
  border-color: var(--primary);
  color: white;
}

/* ---------- History ---------- */

.history-section {
  margin-bottom: var(--spacing-xl);
}

.section-label {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: var(--text-sm);
  font-weight: var(--font-medium);
  color: var(--text-muted);
  margin-bottom: var(--spacing-3);
}

.clear-btn {
  font-size: var(--text-xs);
  color: var(--text-muted);
  background: none;
  border: none;
  cursor: pointer;
  padding: var(--spacing-1) var(--spacing-2);
  border-radius: var(--radius-sm);
  transition:
    color var(--transition-fast),
    background var(--transition-fast);
}

.clear-btn:hover {
  color: var(--error);
  background: var(--error-light);
}

.history-chips {
  display: flex;
  flex-wrap: wrap;
  gap: var(--spacing-2);
}

.history-chip {
  display: inline-flex;
  align-items: center;
  gap: var(--spacing-2);
  padding: var(--spacing-2) var(--spacing-3);
  font-size: var(--text-sm);
  font-family: var(--font-sans);
  color: var(--text-secondary);
  background: var(--bg-secondary);
  border: 1px solid transparent;
  border-radius: var(--radius-full);
  cursor: pointer;
  transition: all var(--transition-fast);
}

.history-chip > button {
  appearance: none;
  border: 0;
  padding: 0;
  background: none;
  color: inherit;
  font: inherit;
  cursor: pointer;
}

.history-chip:hover {
  background: var(--primary-light);
  color: var(--primary);
}

.chip-x {
  font-size: var(--text-base);
  line-height: 1;
  color: var(--text-muted);
  transition: color var(--transition-fast);
}

.history-chip > .chip-x:hover {
  color: var(--error);
}

/* ---------- Results ---------- */

.results-section {
  padding-top: var(--spacing-md);
}

.result-count {
  font-size: var(--text-sm);
  color: var(--text-muted);
  margin-bottom: var(--spacing-lg);
}

.result-count strong {
  color: var(--text-primary);
  font-weight: var(--font-semibold);
}

.result-stack {
  display: flex;
  flex-direction: column;
  gap: var(--spacing-3);
}

/* --- Post card --- */

.post-card {
  display: block;
  padding: var(--spacing-5) var(--spacing-6);
  background: var(--surface-solid);
  border: 1px solid var(--border-solid);
  border-radius: var(--radius-md);
  text-decoration: none;
  transition:
    border-color var(--transition),
    box-shadow var(--transition);
}

.post-card:hover {
  border-color: var(--primary);
  box-shadow: var(--shadow-sm);
}

.post-card-title {
  font-family: var(--font-display);
  font-size: var(--text-xl);
  font-weight: var(--font-semibold);
  color: var(--text-primary);
  margin: 0 0 var(--spacing-2);
  line-height: var(--leading-snug);
  letter-spacing: var(--tracking-tight);
}

.post-card-excerpt {
  font-size: var(--text-sm);
  color: var(--text-secondary);
  line-height: var(--leading-normal);
  margin: 0 0 var(--spacing-3);
}

.post-card-footer {
  display: flex;
  align-items: center;
  gap: var(--spacing-2);
  font-size: var(--text-xs);
  color: var(--text-muted);
}

.post-card-author {
  font-weight: var(--font-medium);
  color: var(--text-secondary);
}

.post-card-dot {
  opacity: 0.4;
}

/* --- User card --- */

.user-card {
  display: flex;
  align-items: center;
  gap: var(--spacing-4);
  padding: var(--spacing-4) var(--spacing-5);
  background: var(--surface-solid);
  border: 1px solid var(--border-solid);
  border-radius: var(--radius-md);
  text-decoration: none;
  transition:
    border-color var(--transition),
    box-shadow var(--transition);
}

.user-card:hover {
  border-color: var(--primary);
  box-shadow: var(--shadow-sm);
}

.user-avatar {
  width: 48px;
  height: 48px;
  border-radius: var(--radius-full);
  object-fit: cover;
  flex-shrink: 0;
}

.user-meta {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.user-display {
  font-size: var(--text-base);
  font-weight: var(--font-semibold);
  color: var(--text-primary);
}

.user-handle {
  font-size: var(--text-sm);
  color: var(--text-muted);
}

/* --- Circle card --- */

.circle-card {
  display: block;
  padding: var(--spacing-5) var(--spacing-6);
  background: var(--surface-solid);
  border: 1px solid var(--border-solid);
  border-radius: var(--radius-md);
  text-decoration: none;
  transition:
    border-color var(--transition),
    box-shadow var(--transition);
}

.circle-card:hover {
  border-color: var(--primary);
  box-shadow: var(--shadow-sm);
}

.circle-card-head {
  display: flex;
  align-items: center;
  gap: var(--spacing-3);
  margin-bottom: var(--spacing-3);
}

.circle-avatar {
  width: 32px;
  height: 32px;
  border-radius: var(--radius-full);
  object-fit: cover;
  flex-shrink: 0;
}

.circle-author {
  font-size: var(--text-sm);
  font-weight: var(--font-semibold);
  color: var(--text-primary);
}

.circle-time {
  font-size: var(--text-xs);
  color: var(--text-muted);
  margin-left: auto;
}

.circle-text {
  font-size: var(--text-sm);
  color: var(--text-secondary);
  line-height: var(--leading-normal);
  margin: 0 0 var(--spacing-3);
}

.circle-topic-row {
  display: flex;
  flex-wrap: wrap;
  gap: var(--spacing-2);
  margin-bottom: var(--spacing-3);
}

.topic-tag {
  font-size: var(--text-xs);
  font-weight: var(--font-medium);
  color: var(--primary);
  background: var(--primary-light);
  padding: 2px var(--spacing-2);
  border-radius: var(--radius-full);
  text-decoration: none;
  transition: background var(--transition-fast);
}

.topic-tag:hover {
  background: var(--primary);
  color: white;
}

.circle-img-row {
  display: flex;
  gap: var(--spacing-2);
}

.circle-thumb {
  width: 72px;
  height: 72px;
  object-fit: cover;
  border-radius: var(--radius);
}

/* --- Tag cloud --- */

.tag-cloud {
  display: flex;
  flex-wrap: wrap;
  gap: var(--spacing-2);
}

.tag-chip {
  padding: var(--spacing-2) var(--spacing-4);
  font-size: var(--text-sm);
  font-weight: var(--font-medium);
  font-family: var(--font-sans);
  color: var(--text-primary);
  background: var(--bg-secondary);
  border: 1px solid var(--border-solid);
  border-radius: var(--radius-full);
  text-decoration: none;
  transition: all var(--transition);
}

.tag-chip:hover {
  background: var(--primary-light);
  color: var(--primary);
  border-color: var(--primary);
}

/* --- Tag inline card (in "all" view) --- */

.tag-inline-card {
  display: flex;
  align-items: center;
  gap: var(--spacing-3);
  padding: var(--spacing-4) var(--spacing-5);
  background: var(--surface-solid);
  border: 1px solid var(--border-solid);
  border-radius: var(--radius-md);
  text-decoration: none;
  transition: border-color var(--transition);
}

.tag-inline-card:hover {
  border-color: var(--primary);
}

.tag-chip-lg {
  font-size: var(--text-base);
  font-weight: var(--font-semibold);
  color: var(--primary);
}

/* --- Topic card --- */

.topic-card {
  display: flex;
  align-items: center;
  gap: var(--spacing-3);
  padding: var(--spacing-4) var(--spacing-5);
  background: var(--surface-solid);
  border: 1px solid var(--border-solid);
  border-radius: var(--radius-md);
  text-decoration: none;
  transition:
    border-color var(--transition),
    box-shadow var(--transition);
}

.topic-card:hover {
  border-color: var(--primary);
  box-shadow: var(--shadow-sm);
}

.topic-hash {
  font-family: var(--font-display);
  font-size: var(--text-2xl);
  font-weight: var(--font-extrabold);
  color: var(--primary);
  line-height: 1;
  flex-shrink: 0;
}

.topic-meta {
  display: flex;
  flex-direction: column;
  gap: 2px;
  flex: 1;
  min-width: 0;
}

.topic-name {
  font-size: var(--text-base);
  font-weight: var(--font-semibold);
  color: var(--text-primary);
}

.topic-desc {
  font-size: var(--text-xs);
  color: var(--text-muted);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.topic-count {
  font-size: var(--text-xs);
  color: var(--text-muted);
  flex-shrink: 0;
}

/* --- Type label --- */

.card-type-label {
  display: inline-block;
  font-size: var(--text-xs);
  font-weight: var(--font-medium);
  color: var(--primary);
  background: var(--primary-light);
  padding: 1px var(--spacing-2);
  border-radius: var(--radius-sm);
  margin-bottom: var(--spacing-2);
}

/* ---------- States ---------- */

.state-block {
  text-align: center;
  padding: var(--spacing-3xl) var(--spacing-lg);
}

.state-text {
  font-size: var(--text-sm);
  color: var(--error);
  margin-bottom: var(--spacing-md);
}

.state-empty-title {
  font-family: var(--font-display);
  font-size: var(--text-xl);
  font-weight: var(--font-semibold);
  color: var(--text-primary);
  margin: 0 0 var(--spacing-2);
}

.state-empty-hint {
  font-size: var(--text-sm);
  color: var(--text-muted);
  margin: 0;
}

.state-end {
  text-align: center;
  font-size: var(--text-xs);
  color: var(--text-muted);
  padding: var(--spacing-lg) 0;
}

/* ---------- Skeleton ---------- */

.skeleton-list {
  display: flex;
  flex-direction: column;
  gap: var(--spacing-3);
}

.skeleton-card {
  padding: var(--spacing-5) var(--spacing-6);
  background: var(--surface-solid);
  border: 1px solid var(--border-solid);
  border-radius: var(--radius-md);
  display: flex;
  flex-direction: column;
  gap: var(--spacing-3);
}

.sk-line {
  height: 14px;
  border-radius: var(--radius-sm);
  background: linear-gradient(
    90deg,
    var(--skeleton-base) 25%,
    var(--skeleton-highlight) 50%,
    var(--skeleton-base) 75%
  );
  background-size: 200% 100%;
  animation: shimmer 1.5s ease-in-out infinite;
}

.sk-w60 {
  width: 60%;
}
.sk-w90 {
  width: 90%;
}
.sk-w35 {
  width: 35%;
}

@keyframes shimmer {
  0% {
    background-position: 200% 0;
  }
  100% {
    background-position: -200% 0;
  }
}

/* ---------- Load more ---------- */

.load-more-row {
  text-align: center;
  padding: var(--spacing-lg) 0;
}

/* ---------- Responsive ---------- */

@media (max-width: 768px) {
  .search-page {
    padding: var(--spacing-lg) var(--spacing-md);
  }

  .search-hero {
    padding: var(--spacing-xl) 0 var(--spacing-lg);
  }

  .search-hero.has-results {
    padding: var(--spacing-md) 0;
  }

  .search-title {
    font-size: var(--text-3xl);
  }

  .search-hero.has-results .search-title {
    font-size: var(--text-xl);
  }

  .search-field {
    font-size: var(--text-base);
    padding: var(--spacing-3) var(--spacing-12) var(--spacing-3) var(--spacing-4);
  }

  .post-card,
  .circle-card,
  .user-card,
  .topic-card,
  .tag-inline-card {
    padding: var(--spacing-4);
  }

  .post-card-title {
    font-size: var(--text-lg);
  }

  .filter-pill {
    padding: var(--spacing-1_5) var(--spacing-3);
    font-size: var(--text-xs);
  }
}

@media (max-width: 480px) {
  .search-title {
    font-size: var(--text-2xl);
  }

  .search-subtitle {
    font-size: var(--text-sm);
  }

  .circle-thumb {
    width: 56px;
    height: 56px;
  }
}
</style>
