<script setup lang="ts">
import type { LoginUser } from './types/account'
import { ref, onMounted } from 'vue'
import { Eye, EyeOff, ArrowUpRight } from 'lucide-vue-next'
import Brand from './Brand.vue'
import Market from './Market.vue'
import { userApi } from './api'

const user = ref<LoginUser | null>(null),
  page = ref(location.hash),
  ready = ref(false)
const account = ref(''),
  password = ref(''),
  confirm = ref('')
const busy = ref(false),
  visible = ref(false),
  error = ref(''),
  registering = ref(false)
function navigate(hash: string) {
  location.hash = hash
}
function switchMode() {
  reset()
  registering.value = !registering.value
}
function reset() {
  password.value = confirm.value = error.value = ''
  visible.value = false
}
function sessionExpired() {
  user.value = null
  reset()
  location.replace('#/login')
}
window.addEventListener('hashchange', () => {
  reset()
  registering.value = false
  page.value = location.hash
  if (user.value && page.value !== '#/home') location.replace('#/home')
})
async function restore() {
  if (busy.value) return
  busy.value = true
  try {
    user.value = await userApi('get/login')
    if (user.value) navigate('/home')
    else if (location.hash === '#/home') navigate('/login')
  } catch (e) {
    error.value = (e as Error).message
  } finally {
    busy.value = false
    ready.value = true
  }
}
onMounted(restore)
document.addEventListener('visibilitychange', () => {
  if (!document.hidden && user.value) restore()
})
async function submit() {
  if (busy.value) return
  error.value = ''
  if (account.value.length < 4) return (error.value = '账号至少需要 4 个字符')
  if (password.value.length < 8) return (error.value = '密码至少需要 8 个字符')
  const data = { userAccount: account.value, userPassword: password.value }
  busy.value = true
  try {
    if (registering.value) {
      if (password.value !== confirm.value)
        return (error.value = '两次输入的密码不一致')
      await userApi('register', { ...data, checkPassword: confirm.value })
      registering.value = false
    }
    user.value = await userApi('login', data)
    reset()
    navigate('/home')
  } catch (e) {
    error.value = (e as Error).message
  } finally {
    busy.value = false
  }
}
async function logout() {
  if (busy.value) return
  busy.value = true
  try {
    try {
      await userApi('logout', {})
    } catch (e) {
      if (await userApi('get/login')) throw e
    }
    user.value = null
    account.value = ''
    navigate('/login')
  } catch (e) {
    error.value = (e as Error).message
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <Market
    v-if="user || (ready && page === '#/preview')"
    :key="user?.id || 'guest'"
    :user="user"
    @logout="logout"
    @expired="sessionExpired"
  />
  <main v-else class="login">
    <Brand />
    <form @submit.prevent="submit">
      <h1>{{ registering ? '创建账号' : '欢迎回来' }}</h1>
      <label
        >账号<input required v-model.trim="account" autocomplete="username"
      /></label>
      <label
        >密码
        <span class="pw">
          <input
            required
            v-model="password"
            :type="visible ? 'text' : 'password'"
            :autocomplete="registering ? 'new-password' : 'current-password'"
          />
          <button
            type="button"
            :aria-label="visible ? '隐藏密码' : '显示密码'"
            @click="visible = !visible"
          >
            <component :is="visible ? EyeOff : Eye" :size="19" />
          </button>
        </span>
      </label>
      <label v-if="registering"
        >确认密码<input
          required
          v-model="confirm"
          :type="visible ? 'text' : 'password'"
          autocomplete="new-password"
      /></label>
      <div class="error" role="alert">{{ error }}</div>
      <button class="primary" :disabled="busy || !ready">
        {{ busy ? '请稍候…' : registering ? '注册并登录' : '登录' }}
      </button>
      <footer>
        {{ registering ? '已有账号？' : '还没有账号？'
        }}<button type="button" :disabled="busy" @click="switchMode">
          {{ registering ? '返回登录' : '立即注册' }}
        </button>
      </footer>
    </form>
    <a href="#/preview" class="preview"
      >预览模拟行情 <ArrowUpRight :size="16"
    /></a>
  </main>
  <button v-if="error && user" class="toast" @click="error = ''">
    {{ error }} ×
  </button>
</template>
