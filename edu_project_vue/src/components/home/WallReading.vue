<script setup lang="ts">
import { computed } from 'vue'
import { formatRelativeTime, getSafeImageUrl } from '@/utils'
import type { Post } from '@/types'
const props = defineProps<{ posts: Post[]; loading: boolean; error: boolean }>()
defineEmits<{ retry: [] }>()
const tags = computed(() =>
  Array.from(
    new Map(props.posts.flatMap((p) => p.tags || []).map((t) => [t.id, t])).values()
  ).slice(0, 6)
)
</script>
<template>
  <aside aria-labelledby="reading-title">
    <header>
      <h2 id="reading-title">新鲜文章</h2>
      <router-link to="/?view=articles">全部 <span aria-hidden="true">→</span></router-link>
    </header>
    <p v-if="loading" role="status">正在加载文章…</p>
    <button v-else-if="error" @click="$emit('retry')">加载失败，点击重试</button>
    <p v-else-if="!posts.length">暂时没有文章</p>
    <router-link
      class="story"
      v-for="(post, n) in posts.slice(0, 3)"
      :key="post.id"
      :to="'/post/' + post.id"
    >
      <img
        v-if="!n && getSafeImageUrl(post.coverImage, '')"
        :src="getSafeImageUrl(post.coverImage, '')"
        alt=""
        @error.once="($event.target as HTMLImageElement).hidden = true"
      />
      <strong>{{ post.title }}</strong>
      <p v-if="!n && post.summary">{{ post.summary }}</p>
      <small
        >{{ post.nickname || post.username || post.authorName }} ·
        {{ formatRelativeTime(post.createTime || post.createdAt) }}</small
      >
    </router-link>
    <template v-if="tags.length">
      <h2>文章标签</h2>
      <div class="topics">
        <router-link v-for="tag in tags" :key="tag.id" :to="'/tag/' + tag.id"
          ># {{ tag.name }}</router-link
        >
      </div>
    </template>
  </aside>
</template>
<style scoped>
aside {
  min-width: 0;
  overflow-wrap: anywhere;
}
header,
.topics {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
header a,
button {
  font-size: 14px;
  color: var(--wall-ink);
}
h2 {
  font-size: 19px;
  font-weight: 700;
}
.story {
  display: block;
  padding: 17px 0;
  border-bottom: 1px solid var(--journal-line);
  color: var(--text-primary);
}
.story strong {
  font-size: 16px;
  line-height: 1.55;
  font-weight: 600;
}
.story:first-of-type strong {
  font-size: 21px;
  font-weight: 680;
}
.story:hover {
  color: var(--wall-ink);
}
.story img {
  width: 100%;
  aspect-ratio: 1.9;
  object-fit: cover;
  object-position: center 36%;
  border-radius: calc(var(--campus-radius) * 0.8);
  margin-bottom: 10px;
}
#campus-blog[data-cover='hidden'] .story img {
  display: none;
}
p {
  font-size: 14px;
  line-height: 1.65;
  margin-top: 8px;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
small {
  font-size: 12px;
  color: var(--text-muted);
  display: block;
  margin-top: 8px;
}
aside > h2 {
  margin: 23px 0 14px;
}
.topics {
  justify-content: flex-start;
  flex-wrap: wrap;
  gap: 8px;
}
.topics a {
  color: var(--wall-ink);
  font-size: 13px;
  padding: 7px 12px;
  border-radius: 20px;
  background: var(--campus-inset);
}
</style>
