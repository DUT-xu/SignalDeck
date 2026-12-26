<script setup lang="ts">
import { FastForward } from 'lucide-vue-next'
defineEmits(['skip'])
</script>

<template>
  <button type="button" class="skip-typing" title="立即显示已收到的文字，后续内容直接显示" @click="$emit('skip')">
    <FastForward :size="14" aria-hidden="true" />跳过动画
  </button>
</template>

<style scoped>
button.skip-typing {
  display:inline-flex; align-items:center; gap:5px; border:1px solid var(--border);
  background:var(--surface); padding:6px 10px; border-radius:8px; color:var(--blue);
  font-size:13px; line-height:1.4; font-weight:550; white-space:nowrap; cursor:pointer;
}
button.skip-typing:is(:hover,:focus-visible) { border-color:var(--blue) }
</style>
