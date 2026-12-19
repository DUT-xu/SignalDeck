<template>
  <!-- 无坐标和报价的装饰图，仅用于尚未生成报告的状态。 -->
  <svg class="illustration" viewBox="0 0 360 136" fill="none" aria-hidden="true">
    <defs>
      <pattern id="analysis-grid" width="24" height="24" patternUnits="userSpaceOnUse">
        <path d="M24 0H0V24" stroke="currentColor" stroke-opacity=".19" />
      </pattern>
      <linearGradient id="analysis-fill" x2="0" y2="1">
        <stop stop-color="currentColor" stop-opacity=".16" />
        <stop offset="1" stop-color="currentColor" stop-opacity="0" />
      </linearGradient>
    </defs>
    <rect width="360" height="136" fill="url(#analysis-grid)" />
    <path d="M0 108 Q55 81 84 91 T148 79 S188 45 216 59 S261 63 280 41 S327 22 360 17 V136 H0Z"
      fill="url(#analysis-fill)" />
    <path d="M0 108 Q55 81 84 91 T148 79 S188 45 216 59 S261 63 280 41 S327 22 360 17"
      stroke="currentColor" stroke-width="2" opacity=".38" />
    <g stroke="currentColor" stroke-width="1.6" stroke-linecap="round">
      <path d="M60 64v32 M84 79v34 M108 70v39 M132 46v45 M156 54v35 M180 23v55 M204 33v33 M228 49v36 M252 36v42 M276 12v49 M300 14v22" />
      <g fill="currentColor">
        <rect x="55" y="71" width="10" height="16" rx="2" />
        <rect x="103" y="80" width="10" height="19" rx="2" />
        <rect x="127" y="56" width="10" height="24" rx="2" />
        <rect x="175" y="33" width="10" height="33" rx="2" />
        <rect x="247" y="45" width="10" height="23" rx="2" />
        <rect x="271" y="21" width="10" height="25" rx="2" />
      </g>
      <g fill="var(--surface)">
        <rect x="79" y="86" width="10" height="17" rx="2" />
        <rect x="151" y="60" width="10" height="13" rx="2" />
        <rect x="199" y="43" width="10" height="15" rx="2" />
        <rect x="223" y="57" width="10" height="18" rx="2" />
        <rect x="295" y="19" width="10" height="10" rx="2" />
      </g>
    </g>
    <path d="M0 122C86 107 105 122 165 93S217 99 273 72 316 52 360 52"
      stroke="currentColor" stroke-width="1.5" stroke-dasharray="4 4" opacity=".48" />
  </svg>
</template>

<style scoped>
.illustration {
  color: var(--blue);
  width: min(88%, 390px);
  mask-image: radial-gradient(ellipse 50% 65%, #000 38%, transparent 100%);
}
</style>
