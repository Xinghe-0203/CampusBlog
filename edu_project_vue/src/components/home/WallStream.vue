<script setup lang="ts">
import { ref, onMounted } from 'vue'
import { topicApi } from '@/api/topic'
import { feeds, useWallFeed, parseTopic } from '@/composables/useWallFeed'
import { provideCircleBookmarks } from '@/composables/useCircleBookmarks'
import CircleBookmarkButton from '@/components/circle/CircleBookmarkButton.vue'
import { useRouter, useRoute } from 'vue-router'
import { toast } from '@/utils/toast'
import { circleApi } from '@/api/circle'
import { useUserStore } from '@/stores/user'
import { formatNumber, formatRelativeTime, getSafeImageUrl } from '@/utils'
import type { CirclePost, Topic } from '@/types'

const user = useUserStore()
const router = useRouter()
const route = useRoute()
const { feed, topicId, needsLogin, entries, busy, failed, hasMore, load, select } = useWallFeed()
provideCircleBookmarks(() => entries.value.map((post) => Number(post.id)))
const topics = ref<Topic[]>([])
onMounted(async () => {
  try {
    const { data } = await topicApi.getHotTopics()
    topics.value = data
  } catch {
    // Topic discovery is optional; keep the selected topic removable and the feed usable.
  }
})

async function toggleLike(post: CirclePost) {
  if (!user.isLoggedIn) {
    await router.push({ name: 'Login', query: { redirect: route.fullPath } })
    return
  }
  if (post._likeLoading) return
  post._likeLoading = true
  try {
    const { data } = await circleApi.toggleLike(post.id)
    post.isLiked = data.action === 'like'
    post.likeCount = data.likeCount
  } catch {
    toast.error('操作失败，请稍后重试')
  } finally {
    post._likeLoading = false
  }
}

const author = (post: CirclePost) =>
  post.userNickname || post.userUsername || post.nickname || '校园用户'
function photos(post: CirclePost) {
  return (post.images || post.imageUrls || [])
    .map((url) => getSafeImageUrl(url, ''))
    .filter((url) => url && !/\.(?:mp4|mov|webm|avi|mkv)(?:$|[?#])/i.test(url))
    .slice(0, 3)
}
</script>
<template>
  <section aria-label="校园动态">
    <router-link class="composer" to="/circle/post">
      <svg
        width="22"
        height="22"
        viewBox="0 0 24 24"
        stroke-width="1.75"
        fill="none"
        stroke="currentColor"
        stroke-linecap="round"
        stroke-linejoin="round"
        aria-hidden="true"
      >
        <path
          d="M13 5H6a3 3 0 0 0-3 3v10a3 3 0 0 0 3 3h10a3 3 0 0 0 3-3v-7M9 15l1-4 9-9 3 3-9 9z"
        />
      </svg>
      <span>分享校园新鲜事…</span><strong>发动态</strong>
    </router-link>
    <div class="feed-controls">
      <div role="group" aria-label="动态筛选">
        <button
          v-for="tab in feeds"
          :key="tab.key"
          type="button"
          :aria-pressed="feed === tab.key"
          @click="select(tab.key)"
        >
          {{ tab.label }}
        </button>
      </div>
      <select
        v-if="feed !== 'following' && (topics.length || topicId)"
        aria-label="按话题筛选动态"
        :value="topicId ?? ''"
        @change="select(feed, parseTopic(($event.target as HTMLSelectElement).value) ?? 0)"
      >
        <option value="">全部话题</option>
        <option v-if="topicId && !topics.some((t) => Number(t.id) === topicId)" :value="topicId">
          当前话题
        </option>
        <option v-for="item in topics" :key="item.id" :value="item.id"># {{ item.name }}</option>
      </select>
      <router-link v-else-if="feed === 'following' && user.isLoggedIn" to="/following"
        >管理关注</router-link
      >
    </div>
    <p v-if="needsLogin">
      <router-link :to="{ name: 'Login', query: { redirect: route.fullPath } }"
        >登录后查看关注动态</router-link
      >
    </p>
    <p v-else-if="!busy && !failed && !entries.length">
      <template v-if="feed === 'following'"
        >关注的同学还没有发布动态。<router-link to="/">看看推荐</router-link></template
      >
      <template v-else-if="topicId"
        >这个话题还没有动态。<button @click="select(feed, 0)">清除筛选</button></template
      >
      <template v-else>还没有动态，来发第一条吧。</template>
    </p>
    <article v-for="post in entries" :key="post.id">
      <header>
        <router-link :to="'/user/' + post.userId" class="person">
          <img
            v-if="post.userAvatar"
            class="avatar"
            :src="getSafeImageUrl(post.userAvatar, '/default-avatar.png')"
            alt=""
          />
          <span v-else class="avatar" :data-tone="post.userId % 4" aria-hidden="true">{{
            Array.from(author(post))[0]
          }}</span>
          <b>{{ author(post) }}</b>
        </router-link>
        <time>{{ formatRelativeTime(post.createTime || post.createdAt) }}</time>
      </header>
      <router-link :to="'/circle/' + post.id" class="body">
        <span>{{ post.content || (post.repostId ? '查看转发' : '查看动态') }}</span>
        <div v-if="photos(post).length" class="gallery">
          <img
            v-for="(url, n) in photos(post)"
            :key="n"
            :src="url"
            alt=""
            loading="lazy"
            @error.once="($event.target as HTMLImageElement).hidden = true"
          />
        </div>
      </router-link>
      <div v-if="post.topicNames?.length" class="topics">
        <template v-for="(name, n) in post.topicNames" :key="n">
          <router-link v-if="post.topicIds?.[n]" :to="'/topic/' + post.topicIds[n]"
            >#{{ name }}</router-link
          >
        </template>
      </div>
      <footer>
        <span v-if="post.location" class="location">{{ post.location }}</span>
        <button
          :disabled="post._likeLoading"
          :aria-pressed="!!post.isLiked"
          @click="toggleLike(post)"
        >
          <svg viewBox="0 0 24 24" aria-hidden="true">
            <path d="M12 21 3.8 12A5.7 5.7 0 0 1 12 4.4 5.7 5.7 0 0 1 20.2 12Z" /></svg
          >{{ post.likeCount ? formatNumber(post.likeCount) + ' 赞' : '赞' }}
        </button>
        <router-link :to="'/circle/' + post.id"
          ><svg viewBox="0 0 24 24" aria-hidden="true">
            <path
              d="M3 11.5C3 6.5 7 3 12 3s9 3.5 9 8.5S17 20 12 20q-2 0-4-1l-5 1.8 1.5-5Q3 14 3 11.5Z"
            /></svg
          >{{
            post.commentCount ? formatNumber(post.commentCount) + ' 条评论' : '评论'
          }}</router-link
        >
        <CircleBookmarkButton :post-id="Number(post.id)" />
      </footer>
    </article>
    <p v-if="busy" role="status">正在加载动态…</p>
    <button v-else-if="failed" type="button" class="more" @click="load">加载失败，点击重试</button>
    <button v-else-if="hasMore" type="button" class="more" @click="load">加载更多动态</button>
    <router-link v-else-if="!needsLogin" class="more" to="/circle"
      >浏览全部动态 <span aria-hidden="true">→</span></router-link
    >
  </section>
</template>
<style scoped>
section {
  min-width: 0;
}
.composer,
header,
.person,
.avatar,
footer,
footer span,
footer button,
footer a,
.topics {
  display: flex;
  align-items: center;
}
.composer {
  gap: 12px;
  border-radius: calc(var(--campus-radius) + 8px);
  border: 1px solid var(--journal-edge);
  box-shadow: var(--journal-shadow);
  background: var(--journal-glass);
  padding: 10px 10px 10px 20px;
  color: var(--text-muted);
  font-size: 15px;
}
.composer svg {
  color: var(--wall-ink);
}
.composer strong {
  margin-left: auto;
  line-height: 1;
  padding: 13px 21px;
  background: var(--wall-ink);
  color: var(--surface);
  font-size: 14px;
  border-radius: 30px;
  white-space: nowrap;
}
.feed-controls,
.feed-controls [role='group'] {
  display: flex;
  align-items: center;
}
.feed-controls {
  justify-content: space-between;
  gap: 10px;
  border-bottom: 1px solid var(--journal-line);
  margin: 14px 0 0;
  font-size: 14px;
}
.feed-controls [role='group'] {
  gap: clamp(12px, 2.1vw, 26px);
}
.feed-controls button {
  line-height: 44px;
  position: relative;
  font-size: 15px;
  color: var(--text-muted);
  white-space: nowrap;
}
.feed-controls button[aria-pressed='true'] {
  font-weight: 650;
  color: var(--wall-ink);
}
.feed-controls button[aria-pressed='true']::after {
  content: '';
  position: absolute;
  left: 3px;
  right: 3px;
  bottom: -1px;
  height: 3px;
  border-radius: 3px;
  background: currentColor;
}
.feed-controls select {
  min-width: 0;
  max-width: 45%;
  border: 0;
  background: transparent;
  font-size: 14px;
  color: var(--text-secondary);
  cursor: pointer;
  overflow: hidden;
  text-overflow: ellipsis;
  padding-block: 9px;
}
.feed-controls select option {
  color: var(--text-primary);
  background: var(--surface);
}
article {
  padding: 22px 0;
  border-bottom: 1px solid var(--journal-line);
  overflow-wrap: anywhere;
}
header {
  gap: 12px;
  justify-content: space-between;
}
.person {
  gap: 11px;
  min-width: 0;
  color: inherit;
}
.person b {
  font-weight: 620;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.avatar {
  width: 38px;
  height: 38px;
  border-radius: 50%;
  flex-shrink: 0;
  object-fit: cover;
  background: color-mix(in srgb, var(--wall-ink) 12%, var(--surface));
  color: var(--wall-ink);
  justify-content: center;
  font-size: 17px;
  font-weight: 600;
}
.avatar[data-tone='1'] {
  color: #644592;
  background: #eee7fd;
}
.avatar[data-tone='2'] {
  color: #176150;
  background: #daf3e9;
}
.avatar[data-tone='3'] {
  color: #8b4c23;
  background: #ffead6;
}
time,
footer,
footer button,
footer a {
  color: var(--text-muted);
  font-size: 13px;
  white-space: nowrap;
}
.body {
  display: block;
  color: var(--text-primary);
  margin-top: 14px;
  line-height: 1.8;
  font-size: 17px;
}
.body span {
  display: -webkit-box;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 5;
  white-space: pre-line;
  overflow: hidden;
}
.gallery {
  display: flex;
  gap: 8px;
  margin-top: 16px;
}
.gallery img {
  object-fit: cover;
  min-width: 0;
  width: 32%;
  aspect-ratio: 1;
  border-radius: calc(var(--campus-radius) * 0.7);
}
.gallery img:only-child {
  width: 100%;
  aspect-ratio: 2.15;
}
.topics {
  gap: 14px;
  flex-wrap: wrap;
  margin-top: 8px;
  font-size: 14px;
}
footer {
  gap: 6px 20px;
  margin-top: 10px;
  flex-wrap: wrap;
}
footer span,
footer button,
footer a {
  gap: 6px;
}
footer svg {
  stroke: currentColor;
  fill: none;
  stroke-width: 1.6;
  stroke-linejoin: round;
  width: 17px;
  height: 17px;
}
.location {
  display: block;
  overflow: hidden;
  text-overflow: ellipsis;
  margin-right: auto;
}
footer button[aria-pressed='true'] svg {
  fill: currentColor;
}
footer button[aria-pressed='true'],
footer button:hover,
a:hover,
.more,
.topics a {
  color: var(--wall-ink);
}
.more {
  display: block;
  width: 100%;
  text-align: center;
  padding: 18px 0 0;
  font-size: 14px;
}
p {
  margin: 26px 0;
  text-align: center;
}
@media (max-width: 650px) {
  .composer {
    padding: 8px 8px 8px 14px;
    font-size: 14px;
    gap: 8px;
  }
  .composer strong {
    font-size: 13px;
    padding: 12px 16px;
  }
  article {
    padding: 18px 0;
  }
  .location {
    width: 100%;
    font-size: 12px;
  }
  .body {
    font-size: 16px;
  }
}
</style>
