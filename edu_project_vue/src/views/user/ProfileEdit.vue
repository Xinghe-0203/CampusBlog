<template>
  <div class="profile-edit-page">
    <div class="edit-hero card">
      <div class="edit-cover">
        <img :src="getSafeImageUrl(form.coverImage, '/default-cover.jpg')" alt="" />
        <div class="cover-gradient"></div>
        <button
          class="cover-upload-btn"
          title="更换封面图"
          @click="coverInputRef?.click()"
          :disabled="busy"
        >
          <svg
            width="18"
            height="18"
            viewBox="0 0 24 24"
            fill="none"
            stroke="currentColor"
            stroke-width="2"
          >
            <path
              d="M23 19a2 2 0 0 1-2 2H3a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2h4l2-3h6l2 3h4a2 2 0 0 1 2 2z"
            />
            <circle cx="12" cy="13" r="4" />
          </svg>
        </button>
        <input
          type="file"
          accept="image/jpeg,image/png,image/gif,image/webp"
          ref="coverInputRef"
          hidden
          @change="upload($event, 'cover')"
        />
      </div>
      <div class="edit-avatar-section">
        <div
          class="avatar-upload"
          role="button"
          tabindex="0"
          :aria-disabled="busy"
          @click="!busy && avatarInput?.click()"
          @keydown.enter.prevent="!busy && avatarInput?.click()"
          @keydown.space.prevent="!busy && avatarInput?.click()"
        >
          <div class="avatar-preview-wrapper">
            <img
              :src="getSafeImageUrl(form.avatar, '/default-avatar.png')"
              alt="头像"
              class="avatar-preview"
            />
            <div class="avatar-overlay">
              <svg
                width="24"
                height="24"
                viewBox="0 0 24 24"
                fill="none"
                stroke="currentColor"
                stroke-width="2"
              >
                <path
                  d="M23 19a2 2 0 0 1-2 2H3a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2h4l2-3h6l2 3h4a2 2 0 0 1 2 2z"
                />
                <circle cx="12" cy="13" r="4" />
              </svg>
              <span>{{ uploading ? '上传中...' : '更换头像' }}</span>
            </div>
          </div>
          <input
            type="file"
            accept="image/jpeg,image/png,image/gif,image/webp"
            @click.stop
            @change="upload($event, 'avatar')"
            ref="avatarInput"
            hidden
          />
        </div>
        <p class="upload-tip">支持 jpg、png、gif、webp，最大 10MB</p>
      </div>
    </div>

    <div class="edit-card card">
      <div class="edit-header">
        <h2>编辑个人资料</h2>
        <router-link to="/profile" class="btn btn-ghost btn-sm">返回主页</router-link>
      </div>

      <p v-if="!editing" role="alert">账号已切换，请重新打开编辑页面。</p>
      <div v-else-if="loadError" role="alert">
        {{ loadError }} <button type="button" class="btn" @click="loadProfile">重试</button>
      </div>
      <p v-else-if="!ready" role="status">正在读取个人资料…</p>
      <form v-else class="edit-form" @submit.prevent="handleSubmit">
        <div class="form-group float-label-group">
          <input
            v-model="form.nickname"
            :disabled="busy"
            type="text"
            class="form-input"
            :class="{ error: errors.nickname }"
            placeholder=" "
            maxlength="20"
            @input="validateNickname"
          />
          <label class="float-label">昵称</label>
          <span class="char-count-top" :class="{ warn: (form.nickname || '').length >= 18 }"
            >{{ (form.nickname || '').length }}/20</span
          >
          <span v-if="errors.nickname" class="form-error">{{ errors.nickname }}</span>
        </div>

        <div class="form-group float-label-group">
          <textarea
            v-model="form.bio"
            :disabled="busy"
            class="form-input"
            :class="{ error: errors.bio }"
            placeholder=" "
            rows="4"
            maxlength="200"
            @input="validateBio"
          ></textarea>
          <label class="float-label">个人简介</label>
          <span class="char-count-bottom" :class="{ warn: (form.bio || '').length >= 180 }"
            >{{ (form.bio || '').length }}/200</span
          >
          <span v-if="errors.bio" class="form-error">{{ errors.bio }}</span>
        </div>

        <div class="form-group float-label-group">
          <input
            :value="userStore.user?.email"
            type="email"
            class="form-input"
            disabled
            placeholder=" "
          />
          <label class="float-label">邮箱</label>
          <span class="form-hint">邮箱不可修改</span>
        </div>

        <div class="form-actions">
          <router-link to="/profile" class="btn btn-ghost">取消</router-link>
          <button type="submit" class="btn btn-primary" :disabled="busy || !dirty">
            <template v-if="loading">
              <span class="btn-spinner"></span>
              保存中...
            </template>
            <template v-else>
              <svg
                width="16"
                height="16"
                viewBox="0 0 24 24"
                fill="none"
                stroke="currentColor"
                stroke-width="2"
              >
                <path d="M19 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h11l5 5v11a2 2 0 0 1-2 2z" />
                <polyline points="17 21 17 13 7 13 7 21" />
                <polyline points="7 3 7 8 15 8" />
              </svg>
              保存修改
            </template>
          </button>
        </div>
      </form>
    </div>
  </div>
  <ConfirmDialog />
</template>

<script setup lang="ts">
import { computed, ref, reactive, onMounted, onScopeDispose } from 'vue'
import { useRouter, onBeforeRouteLeave } from 'vue-router'
import { useUserStore } from '@/stores/user'
import { userApi } from '@/api/user'
import { mediaApi } from '@/api/media'
import { requestErrorMessage } from '@/api/error'
import { getSafeImageUrl } from '@/utils'
import { toast } from '@/utils/toast'
import { useConfirm } from '@/composables/useConfirm'

const router = useRouter()
const userStore = useUserStore()
const { confirm, ConfirmDialog } = useConfirm()
const owner = userStore.userId
const editing = computed(() => owner !== undefined && userStore.userId === owner)
let active = true
onScopeDispose(() => {
  active = false
})

const loading = ref(false)
const uploading = ref(false)
const ready = ref(false)
const loadError = ref('')
const busy = computed(() => loading.value || uploading.value || !ready.value || !editing.value)
const avatarInput = ref<HTMLInputElement | null>(null)
const coverInputRef = ref<HTMLInputElement | null>(null)
const form = reactive({ nickname: '', bio: '', avatar: '', coverImage: '' })
const saved = reactive({ ...form })
const errors = reactive({ nickname: '', bio: '' })
const dirty = computed(
  () =>
    ready.value &&
    (Object.keys(saved) as (keyof typeof saved)[]).some((key) => form[key] !== saved[key])
)

onBeforeRouteLeave(async () => {
  if (editing.value && dirty.value) return confirm('有未保存的修改，确定离开吗？')
})

async function loadProfile() {
  if (!owner || !editing.value || loading.value) return
  loading.value = true
  loadError.value = ''
  try {
    // Login returns a compact snapshot: never initialize the editor with an invented empty bio.
    const { data } = await userApi.getUserById(owner)
    if (!active || !editing.value) return
    if (data.id !== owner) throw new Error('profile changed')
    Object.assign(form, {
      nickname: data.nickname ?? '',
      bio: data.bio ?? '',
      avatar: data.avatar ?? '',
      coverImage: data.coverImage ?? ''
    })
    Object.assign(saved, form)
    userStore.updateUserInfo({ ...form })
    ready.value = true
  } catch (reason) {
    if (active) loadError.value = requestErrorMessage(reason, '资料加载失败，请重试')
  } finally {
    loading.value = false
  }
}
onMounted(loadProfile)

function validateNickname() {
  const name = form.nickname.trim()
  errors.nickname = !name ? '昵称不能为空' : name.length < 2 ? '昵称至少2个字符' : ''
}
function validateBio() {
  errors.bio = form.bio.length > 200 ? '个人简介不能超过200个字符' : ''
}

async function upload(event: Event, kind: 'avatar' | 'cover') {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0]
  input.value = ''
  if (!file || busy.value) return
  uploading.value = true
  try {
    const { data } = await mediaApi.uploadFile(file, kind)
    if (!active || !editing.value) return
    if (!data.fileUrl) throw new Error('missing media path')
    form[kind === 'avatar' ? 'avatar' : 'coverImage'] = data.fileUrl
    toast.success('图片已上传，保存修改后生效')
  } catch (reason) {
    if (active) toast.error(requestErrorMessage(reason, '上传失败，请重试'))
  } finally {
    uploading.value = false
  }
}

async function handleSubmit() {
  if (busy.value) return
  validateNickname()
  validateBio()
  if (errors.nickname || errors.bio) {
    toast.warning('请修正错误后重试')
    return
  }
  loading.value = true
  let persisted = false
  try {
    // The profile, avatar and cover are separate operations. Commit each displayed baseline
    // only after the corresponding server operation succeeds so retry skips saved changes.
    if (form.nickname !== saved.nickname || form.bio !== saved.bio) {
      const result = await userStore.updateProfile({
        nickname: form.nickname.trim(),
        bio: form.bio
      })
      if (!active || !editing.value) return
      if (!result.success) {
        toast.error(result.message || '保存失败')
        return
      }
      saved.nickname = form.nickname = form.nickname.trim()
      saved.bio = form.bio
      persisted = true
    }
    if (form.avatar !== saved.avatar) {
      await userApi.updateAvatar(form.avatar)
      if (!active || !editing.value) return
      userStore.updateAvatar(form.avatar)
      saved.avatar = form.avatar
      persisted = true
    }
    if (form.coverImage !== saved.coverImage) {
      await userApi.updateCoverImage(form.coverImage)
      if (!active || !editing.value) return
      userStore.updateCoverImage(form.coverImage)
      saved.coverImage = form.coverImage
    }
    toast.success('保存成功')
    await router.push('/profile')
  } catch (reason) {
    if (active)
      toast.error(
        (persisted ? '部分资料已保存。' : '') + requestErrorMessage(reason, '保存失败，请重试')
      )
  } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.profile-edit-page {
  max-width: 700px;
  margin: 0 auto;
  padding: 24px;
  display: flex;
  flex-direction: column;
  gap: 24px;
}

.edit-hero {
  overflow: visible;
  border-radius: var(--radius-xl);
}

.edit-cover {
  position: relative;
  height: 160px;
  overflow: hidden;
  border-radius: var(--radius-xl) var(--radius-xl) 0 0;
}

.edit-cover img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.cover-gradient {
  position: absolute;
  inset: 0;
  background: linear-gradient(180deg, transparent 50%, rgba(0, 0, 0, 0.5));
}

.cover-upload-btn {
  position: absolute;
  bottom: 12px;
  right: 12px;
  width: 36px;
  height: 36px;
  border-radius: var(--radius-full);
  background: rgba(0, 0, 0, 0.5);
  backdrop-filter: blur(8px);
  -webkit-backdrop-filter: blur(8px);
  color: #fff;
  border: 1px solid rgba(255, 255, 255, 0.2);
  cursor: pointer;
  display: flex;
  align-items: center;
  justify-content: center;
  opacity: 0;
  transition: all var(--transition);
  z-index: 2;
}

.edit-cover:hover .cover-upload-btn {
  opacity: 1;
}

.cover-upload-btn:hover {
  background: rgba(0, 0, 0, 0.7);
  transform: scale(1.05);
}

.cover-upload-btn:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}

.edit-avatar-section {
  padding: 0 24px 20px;
  display: flex;
  flex-direction: column;
  align-items: center;
}

.avatar-upload {
  margin-top: -48px;
  cursor: pointer;
  position: relative;
  z-index: 2;
}

.avatar-preview-wrapper {
  position: relative;
  width: 96px;
  height: 96px;
  border-radius: var(--radius-full);
  overflow: hidden;
  box-shadow: var(--shadow-lg);
  border: 4px solid var(--surface-solid);
  transition: transform var(--transition);
}

.avatar-preview-wrapper:hover {
  transform: scale(1.05);
}

.avatar-preview {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.avatar-overlay {
  position: absolute;
  inset: 0;
  background: rgba(0, 0, 0, 0.55);
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 4px;
  color: white;
  opacity: 0;
  transition: opacity var(--transition);
}

.avatar-preview-wrapper:hover .avatar-overlay {
  opacity: 1;
}

.avatar-overlay svg {
  width: 22px;
  height: 22px;
}

.avatar-overlay span {
  font-size: 0.6875rem;
  font-weight: 500;
}

.upload-tip {
  font-size: 0.75rem;
  color: var(--text-muted);
  text-align: center;
  margin: 8px 0 0;
}

.edit-card {
  padding: 28px;
  border-radius: var(--radius-xl);
}

.edit-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 28px;
}

.edit-header h2 {
  font-size: 1.25rem;
  font-weight: 700;
  color: var(--text-primary);
}

.edit-form {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.float-label-group {
  position: relative;
  margin-bottom: 20px;
}

.float-label-group .form-input {
  padding: 20px 14px 6px;
  border-radius: var(--radius);
}

.float-label-group textarea.form-input {
  padding: 22px 14px 10px;
  min-height: 100px;
}

.float-label {
  position: absolute;
  left: 14px;
  top: 50%;
  transform: translateY(-50%);
  font-size: 0.875rem;
  color: var(--text-muted);
  pointer-events: none;
  transition: all var(--transition);
  background: var(--surface);
  padding: 0 4px;
}

.float-label-group textarea ~ .float-label {
  top: 22px;
  transform: none;
}

.float-label-group .form-input:focus ~ .float-label,
.float-label-group .form-input:not(:placeholder-shown) ~ .float-label,
.float-label-group .form-input:disabled ~ .float-label {
  top: 6px;
  transform: none;
  font-size: 0.6875rem;
  color: var(--primary);
}

.float-label-group .form-input:disabled ~ .float-label {
  color: var(--text-muted);
}

.float-label-group .form-input.error ~ .float-label {
  color: var(--error);
}

.char-count-top {
  position: absolute;
  right: 14px;
  top: 50%;
  transform: translateY(-50%);
  font-size: 0.6875rem;
  color: var(--text-muted);
  pointer-events: none;
  transition: color var(--transition);
}

.char-count-top.warn {
  color: var(--warning);
}

.char-count-bottom {
  display: block;
  text-align: right;
  font-size: 0.6875rem;
  color: var(--text-muted);
  margin-top: 4px;
  transition: color var(--transition);
}

.char-count-bottom.warn {
  color: var(--warning);
}

.form-hint {
  display: block;
  font-size: 0.6875rem;
  color: var(--text-muted);
  margin-top: 4px;
}

.form-error {
  display: block;
  font-size: 0.6875rem;
  color: var(--error);
  margin-top: 4px;
}

.form-actions {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
  margin-top: 28px;
  padding-top: 20px;
  border-top: 1px solid var(--glass-border);
}

.btn-spinner {
  display: inline-block;
  width: 14px;
  height: 14px;
  border: 2px solid transparent;
  border-top-color: currentColor;
  border-radius: var(--radius-full);
  animation: spin 0.6s linear infinite;
}

@keyframes spin {
  to {
    transform: rotate(360deg);
  }
}

@media (max-width: 768px) {
  .profile-edit-page {
    padding: 16px;
    gap: 16px;
  }

  .edit-card {
    padding: 20px;
  }

  .edit-cover {
    height: 120px;
  }
}
</style>
