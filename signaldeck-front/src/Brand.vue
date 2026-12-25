<script setup lang="ts">
import { useId } from 'vue'

const gradientId = useId()
</script>

<template>
  <div class="brand" role="img" aria-label="SignalDeck">
    <span class="brand-mark" aria-hidden="true"></span>
    <!-- 字标共用基线和倾角，单独绘制 i 的蓝色短划，与左侧标志呼应。 -->
    <svg class="wordmark" aria-hidden="true" viewBox="0 0 552 106" fill="currentColor" fill-rule="evenodd">
      <!-- 所有字母共用一条渐变，切换主题时只替换色值。 -->
      <defs>
        <linearGradient :id="gradientId" gradientUnits="userSpaceOnUse" x1="0" x2="540">
          <stop offset="28%" stop-color="currentColor" />
          <stop offset="98%" stop-color="var(--brand-end)" />
        </linearGradient>
      </defs>
      <g transform="translate(13 0) skewX(-8)" :fill="`url(#${gradientId}) currentColor`">
        <!-- Signal -->
        <path d="M60 30H43C42 24 38 22 31 22C24 22 20 25 20 29C20 40 61 33 61 60C61 75 49 83 31 83C13 83 2 74 1 58H19C20 65 25 69 32 69C39 69 44 66 44 61C44 49 3 56 3 30C3 17 14 9 31 9C48 9 59 17 60 30Z" />
        <path d="M67 28H83V82H67Z" />
        <path class="wordmark-dot" d="M68 5H85L82 21H65Z" />
        <path d="M129 28H145V77C145 94 134 103 116 103C101 103 91 97 90 86H106C108 89 111 91 117 91C125 91 129 86 129 79V73C125 78 119 80 113 80C99 80 89 69 89 54C89 38 99 27 113 27C120 27 126 30 129 35ZM117 41C110 41 105 46 105 54C105 62 110 67 117 67C124 67 129 62 129 54C129 46 124 41 117 41Z" />
        <path d="M152 28H168V35C172 30 177 27 185 27C198 27 205 35 205 49V82H189V52C189 45 186 41 179 41C172 41 168 46 168 53V82H152Z" />
        <path d="M212 45C213 34 223 27 238 27C254 27 263 34 263 48V82H248V76C244 81 238 83 230 83C218 83 210 77 210 67C210 56 218 51 232 49L247 47V46C247 41 244 39 238 39C232 39 229 41 228 45ZM247 57L235 59C229 60 226 62 226 66C226 70 229 72 234 72C242 72 247 67 247 60Z" />
        <path d="M270 8H286V82H270Z" />
        <!-- Deck -->
        <path d="M295 10H322C346 10 359 24 359 46C359 68 346 82 322 82H295ZM312 25V67H322C335 67 342 60 342 46C342 32 335 25 322 25Z" />
        <path d="M418 60H379C380 67 385 71 392 71C397 71 401 69 403 65H418C415 77 405 83 391 83C374 83 363 72 363 55C363 38 375 27 391 27C409 27 420 40 418 60ZM379 49H402C401 43 397 39 391 39C385 39 381 42 379 49Z" />
        <path d="M476 48H460C459 43 455 40 450 40C442 40 438 46 438 55C438 64 442 70 450 70C455 70 459 67 460 62H476C474 75 464 83 450 83C433 83 422 72 422 55C422 38 433 27 450 27C464 27 474 35 476 48Z" />
        <path d="M482 8H498V50L517 28H537L515 51L538 82H518L504 62L498 68V82H482Z" />
      </g>
    </svg>
  </div>
</template>
