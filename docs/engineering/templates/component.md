# 只读指标组件骨架

放在现有市场主题容器内使用。由父组件控制请求、取消和重试，成功时传入已按业务口径格式化的字符串。

```vue
<script setup lang="ts">
type State =
  | { kind: 'loading' }
  | { kind: 'empty' }
  | { kind: 'error' }
  | { kind: 'ready', value: string, asOf: string }

defineProps<{ label: string, state: State }>()
defineEmits<{ retry: [] }>()
</script>

<template>
  <section class="metric" :aria-label="label" :aria-busy="state.kind === 'loading'">
    <strong>{{ label }}</strong>
    <div role="status">
      <span v-if="state.kind === 'loading'">加载中…</span>
      <span v-else-if="state.kind === 'empty'">暂无数据</span>
      <template v-else-if="state.kind === 'error'">
        加载失败
        <button type="button" @click="$emit('retry')">重试</button>
      </template>
      <template v-else>
        {{ state.value }} <small>截至 {{ state.asOf }}</small>
      </template>
    </div>
  </section>
</template>

<style scoped>
.metric { padding: 16px; background: var(--surface); color: var(--ink); border: 1px solid var(--border); }
.metric div { min-height: 2em; font-variant-numeric: tabular-nums; overflow-wrap: anywhere; }
.metric small { color: var(--muted); }
.metric button { color: var(--blue); }
</style>
```

若允许继续展示旧值，补充独立的陈旧状态和上次成功时间。切换标的时按新请求重置。
