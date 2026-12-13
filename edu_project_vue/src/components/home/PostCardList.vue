<script setup lang="ts">
import { formatNumber, formatRelativeTime, getSafeImageUrl } from '@/utils'
import type { Post } from '@/types'

defineProps<{ posts: Post[]; loading: boolean; error: boolean }>()
defineEmits<{ retry: [] }>()
</script>

<template>
  <div v-if="loading" role="status" aria-busy="true" aria-label="加载中">
    <div v-for="n in 3" :key="n" class="skeleton placeholder"></div>
  </div>
  <div v-else-if="error" class="notice" role="alert">
    <h3>文章加载失败</h3>
    <button @click="$emit('retry')">重新加载</button>
  </div>
  <div v-else-if="!posts.length" class="notice">
    <h3>暂时没有文章</h3>
    <router-link to="/post-edit">写一篇文章</router-link>
  </div>
  <div v-else class="article-list">
    <article v-for="post in posts" :key="post.id">
      <div class="copy">
        <div class="byline">
          <router-link class="author" :to="'/user/' + (post.userId ?? post.authorId)">
            <img
              :src="getSafeImageUrl(post.avatar || post.authorAvatar, '/default-avatar.png')"
              alt=""
              loading="lazy"
            />
            <span>{{ post.nickname || post.username || post.authorName }}</span>
          </router-link>
          <time>{{ formatRelativeTime(post.createTime || post.createdAt) }}</time>
        </div>
        <h3>
          <router-link :to="'/post/' + post.id">{{ post.title }}</router-link>
        </h3>
        <p v-if="post.summary">{{ post.summary }}</p>
        <footer>
          <router-link
            class="tag"
            v-for="tag in post.tags?.slice(0, 2)"
            :key="tag.id"
            :to="'/tag/' + tag.id"
            ># {{ tag.name }}</router-link
          >
          <span>{{ formatNumber(post.viewCount) }} 阅读</span>
          <span>{{ formatNumber(post.likeCount) }} 赞</span>
          <span>{{ formatNumber(post.commentCount) }} 评论</span>
        </footer>
      </div>
      <img
        v-if="post.coverImage"
        class="cover"
        :src="getSafeImageUrl(post.coverImage)"
        alt=""
        loading="lazy"
      />
    </article>
  </div>
</template>

<style scoped>
.article-list {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 14px;
}
article,
.notice {
  background: var(--campus-panel);
  border: 1px solid var(--campus-border);
  border-radius: var(--campus-radius);
  box-shadow: var(--campus-shadow);
}
.notice {
  text-align: center;
  padding: 40px 16px;
}
.notice h3 {
  font-size: 19px;
  margin-bottom: 12px;
}
.notice button {
  color: var(--accent);
  padding: 10px;
}
article {
  position: relative;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 20px;
  padding: clamp(16px, 2vw, 24px);
}
.placeholder {
  height: 172px;
  border-radius: var(--campus-radius);
  margin-bottom: 14px;
}
.copy {
  min-width: 0;
  overflow-wrap: anywhere;
}
.byline,
.author,
footer {
  display: flex;
  align-items: center;
  gap: 10px;
  color: var(--text-muted);
  font-size: 13px;
}
.author,
.tag {
  position: relative;
  z-index: 1;
}
.author {
  gap: 8px;
  color: var(--text-secondary);
  min-width: 0;
  max-width: 65%;
}
.author span {
  white-space: nowrap;
  text-overflow: ellipsis;
  overflow: hidden;
}
.author img {
  width: 26px;
  height: 26px;
  object-fit: cover;
  border-radius: 50%;
}
h3 {
  font-size: clamp(18px, 1.65vw, 22px);
  line-height: 1.42;
  letter-spacing: 0;
  margin: 10px 0 6px;
}
h3 a {
  color: var(--text-primary);
}
h3 a::after {
  position: absolute;
  inset: 0;
  content: '';
  border-radius: var(--campus-radius);
}
h3 a:hover,
.author:hover {
  color: var(--primary);
}
p {
  line-height: 1.7;
  font-size: 15px;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
footer {
  margin-top: 16px;
  flex-wrap: wrap;
  gap: 6px 12px;
}
.tag {
  color: var(--primary);
  background: var(--primary-light);
  border-radius: 12px;
  padding: 2px 9px;
}
.cover {
  width: clamp(110px, 20%, 180px);
  aspect-ratio: 1.35;
  object-fit: cover;
  border-radius: calc(var(--campus-radius) * 0.65);
}
@media (max-width: 580px) {
  article {
    align-items: stretch;
    flex-direction: column-reverse;
    gap: 12px;
  }
  .cover {
    width: 100%;
    aspect-ratio: 2.35;
  }
  footer {
    font-size: 12px;
  }
}
</style>
