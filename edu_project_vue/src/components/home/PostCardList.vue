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
        <h2>
          <router-link :to="'/post/' + post.id">{{ post.title }}</router-link>
        </h2>
        <p v-if="post.summary">{{ post.summary }}</p>
        <footer>
          <router-link class="author" :to="'/user/' + (post.userId ?? post.authorId)">
            <img
              v-if="post.avatar || post.authorAvatar"
              :src="getSafeImageUrl(post.avatar || post.authorAvatar)"
              alt=""
              loading="lazy"
            />
            <span>{{ post.nickname || post.username || post.authorName }}</span>
          </router-link>
          <time>{{ formatRelativeTime(post.createTime || post.createdAt) }}</time>
          <router-link
            class="article-topic"
            v-for="tag in post.tags?.slice(0, 2)"
            :key="tag.id"
            :to="'/tag/' + tag.id"
            >{{ tag.name }}</router-link
          >
          <span v-if="post.viewCount">{{ formatNumber(post.viewCount) }} 阅读</span>
          <span v-if="post.likeCount">{{ formatNumber(post.likeCount) }} 赞</span>
          <span v-if="post.commentCount">{{ formatNumber(post.commentCount) }} 评论</span>
        </footer>
      </div>
      <img
        v-if="post.coverImage && getSafeImageUrl(post.coverImage)"
        class="cover"
        :src="getSafeImageUrl(post.coverImage)"
        alt=""
        loading="lazy"
      />
    </article>
  </div>
</template>

<style scoped>
article {
  position: relative;
  display: flex;
  gap: 32px;
  align-items: center;
  justify-content: space-between;
  padding: clamp(30px, 4.2vw, 44px) 0;
  border-bottom: 1px solid var(--journal-line);
}
.copy {
  min-width: 0;
  overflow-wrap: anywhere;
}
.placeholder {
  height: 144px;
  border-radius: var(--campus-radius);
  margin-top: 28px;
}
.notice {
  text-align: center;
  padding: 64px 0;
}
.notice h3 {
  font-size: 20px;
  margin-bottom: 16px;
}
.notice button {
  color: var(--accent);
  padding: 12px;
}
h2 {
  font-weight: 680;
  font-size: clamp(21px, 2.25vw, 27px);
  line-height: 1.44;
  letter-spacing: -0.015em;
  text-wrap: balance;
}
h2 a {
  color: var(--text-primary);
}
h2 a::after {
  position: absolute;
  content: '';
  inset: 0;
}
h2 a:hover,
.author:hover,
.article-topic:hover {
  color: var(--primary);
}
p {
  line-height: 1.8;
  font-size: clamp(15px, 1.4vw, 17px);
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  margin-top: 10px;
}
footer,
.author,
.article-topic,
footer span,
time {
  display: flex;
  align-items: center;
}
footer {
  margin-top: 18px;
  flex-wrap: wrap;
  gap: 7px 12px;
  font-size: 13px;
  color: var(--text-muted);
}
.author,
.article-topic {
  position: relative;
  z-index: 1;
  gap: 7px;
  color: inherit;
}
.author {
  max-width: 60%;
  color: var(--text-secondary);
  font-weight: 520;
}
.author span {
  display: block;
  text-overflow: ellipsis;
  overflow: hidden;
  white-space: nowrap;
}
.author img {
  width: 21px;
  height: 21px;
  object-fit: cover;
  border-radius: 50%;
}
footer > :not(:first-child)::before {
  content: '';
  width: 3px;
  height: 3px;
  flex-shrink: 0;
  background: currentColor;
  opacity: 0.5;
  border-radius: 50%;
  margin-right: 12px;
}
footer .article-topic {
  gap: 0;
}
.cover {
  width: clamp(150px, 26%, 200px);
  aspect-ratio: 1.5;
  object-fit: cover;
  flex-shrink: 0;
  border-radius: calc(var(--campus-radius) * 0.8);
}
#campus-blog[data-cover='hidden'] .cover {
  display: none;
}
@media (max-width: 600px) {
  article {
    flex-direction: column-reverse;
    align-items: stretch;
    gap: 16px;
  }
  .cover {
    width: 100%;
    aspect-ratio: 2.2;
  }
  footer {
    margin-top: 14px;
    gap: 5px 10px;
  }
  footer > :not(:first-child)::before {
    margin-right: 10px;
  }
  p {
    margin-top: 8px;
  }
}
</style>
