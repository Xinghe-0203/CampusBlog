<script setup lang="ts">
import { ref } from 'vue'
import { trendingApi } from '@/api/trending'
import { statsApi } from '@/api/admin'
import { formatNumber } from '@/utils'
import type { Post, Tag, CommunityStats } from '@/types'

const panel = ref<HTMLDialogElement>()
const hotPosts = ref<Post[]>([])
const hotTags = ref<Tag[]>([])
const stats = ref<Partial<CommunityStats>>({})
const pending = ref(false)
const failed = ref(false)
let loaded = false

async function discover() {
  if (!panel.value?.open) panel.value?.showModal()
  if (loaded || pending.value) return
  pending.value = true
  failed.value = false
  const [popular, tags, summary] = await Promise.allSettled([
    trendingApi.getHotPosts({ pageNum: 1, pageSize: 5 }),
    trendingApi.getHotTags(),
    statsApi.getCommunityStats()
  ])
  if (popular.status === 'fulfilled') hotPosts.value = popular.value.data?.records || []
  if (tags.status === 'fulfilled') hotTags.value = tags.value.data?.records || []
  if (summary.status === 'fulfilled') stats.value = summary.value.data || {}
  failed.value = [popular, tags, summary].some((r) => r.status === 'rejected')
  loaded = !failed.value
  pending.value = false
}
</script>

<template>
  <button class="discover" aria-haspopup="dialog" @click="discover">
    <svg
      width="18"
      height="18"
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      stroke-width="1.6"
      aria-hidden="true"
    >
      <circle cx="12" cy="12" r="9.5" />
      <path d="m16 8-2.6 5.4L8 16l2.6-5.4L16 8Z" stroke-linejoin="round" />
    </svg>
    发现
  </button>
  <dialog
    ref="panel"
    class="campus-dialog"
    aria-labelledby="discovery-title"
    @click.self="panel?.close()"
  >
    <div class="discovery">
      <header>
        <h2 id="discovery-title">校园发现</h2>
        <button aria-label="关闭" @click="panel?.close()">×</button>
      </header>
      <p v-if="pending" role="status">正在加载…</p>
      <template v-else>
        <h3>热门文章</h3>
        <ol>
          <li v-for="item in hotPosts" :key="item.id">
            <router-link :to="'/post/' + item.id">{{ item.title }}</router-link>
            <small>{{ formatNumber(item.viewCount || 0) }} 阅读</small>
          </li>
        </ol>
        <p v-if="!hotPosts.length">暂无热门文章</p>
        <h3>热门标签</h3>
        <div class="tags">
          <router-link v-for="tag in hotTags" :key="tag.id" :to="'/tag/' + tag.id"
            ># {{ tag.name }} <small>{{ tag.postCount }}</small></router-link
          >
        </div>
        <p v-if="!hotTags.length">暂无热门标签</p>
        <footer v-if="stats.postCount != null">
          <span>{{ formatNumber(stats.postCount) }} 篇文章</span>
          <span>{{ formatNumber(stats.userCount || 0) }} 位用户</span>
          <span>{{ formatNumber(stats.commentCount || 0) }} 条评论</span>
          <span>{{ formatNumber(stats.tagCount || 0) }} 个标签</span>
        </footer>
        <button v-if="failed" class="retry" @click="discover">部分数据未能加载，点击重试</button>
      </template>
    </div>
  </dialog>
</template>

<style scoped>
button,
header,
li,
.tags,
footer {
  display: flex;
  align-items: center;
  gap: 10px;
}
button {
  justify-content: center;
  min-height: 40px;
  color: var(--text-secondary);
}
button:hover,
a:hover {
  color: var(--primary);
}
.discover {
  gap: 6px;
  padding: 0 16px;
  min-height: 42px;
  border-radius: 36px;
  font-size: 14px;
  color: var(--text-primary);
  background: var(--journal-glass);
  border: 1px solid var(--journal-edge);
  box-shadow: var(--journal-shadow);
  backdrop-filter: var(--campus-filter);
  -webkit-backdrop-filter: var(--campus-filter);
}
dialog {
  margin: auto;
  width: min(470px, calc(100% - 32px));
  max-width: none;
  max-height: calc(100dvh - 48px);
  background: var(--campus-nav);
  border: 1px solid var(--journal-edge);
  border-radius: var(--campus-radius);
  box-shadow: var(--campus-shadow);
  backdrop-filter: var(--campus-filter);
  -webkit-backdrop-filter: var(--campus-filter);
  color: var(--text-primary);
}
dialog::backdrop {
  background: rgb(12 25 47 / 24%);
}
.discovery {
  padding: 20px clamp(20px, 4vw, 30px) 26px;
  overflow-wrap: anywhere;
}
header,
li {
  justify-content: space-between;
}
header button {
  font-size: 24px;
  min-width: 40px;
}
h2 {
  font-size: 22px;
}
h3 {
  font-size: 16px;
  margin: 22px 0 10px;
}
li {
  padding: 9px 0;
  line-height: 1.5;
}
a {
  color: inherit;
  font-size: 15px;
}
small,
footer {
  color: var(--text-muted);
  font-size: 13px;
  white-space: nowrap;
}
.tags,
footer {
  flex-wrap: wrap;
  gap: 10px 16px;
}
.tags a {
  color: var(--primary);
}
footer {
  margin-top: 22px;
  padding-top: 18px;
  border-top: 1px solid var(--journal-line);
}
.retry {
  margin-top: 12px;
}
</style>
