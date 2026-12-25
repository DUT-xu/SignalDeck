<script setup lang="ts">
import { computed } from 'vue'
import { listingBoard } from './quotes'

const props = defineProps({ code: String, full: Boolean })
const board = computed(() => listingBoard(props.code))
</script>

<template>
  <span v-if="board" class="board-badge" :data-board="board.label"
    :title="board.name" :aria-label="board.name">{{ full ? board.name : board.label }}</span>
</template>
