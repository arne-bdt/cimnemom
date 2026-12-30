<script setup>
import { fill, formatNumber } from '../../lib/texts/index.js'
import { useTexts } from './texts.js'

const { lang, texts } = useTexts()
</script>

<template>
  <figure class="grid-diagram">
    <svg viewBox="0 0 740 325" role="img" :aria-label="texts.storfors.label">
      <g class="station"><rect x="20" y="30" width="700" height="250" rx="8" /><text x="370" y="20">STORFORS AT131, 135 kV</text></g>
      <path d="M130 70V170M130 170V250M300 70V170M300 170V250M470 70V170M470 170V250M640 70V250M130 170H70V305M300 170H240V305M470 170H410V292" class="wire" />
      <g class="busbar"><path d="M50 70H690M50 250H690" /></g><circle cx="410" cy="305" r="13" class="coil" /><text x="410" y="310">G</text>
      <circle cx="130" cy="90" r="7" class="closed" />
      <rect x="123" y="108" width="14" height="14" class="closed" />
      <circle cx="130" cy="140" r="7" class="closed" />
      <circle cx="130" cy="215" r="7" class="open" />
      <circle cx="300" cy="90" r="7" class="closed" />
      <rect x="293" y="108" width="14" height="14" class="closed" />
      <circle cx="300" cy="140" r="7" class="closed" />
      <circle cx="300" cy="215" r="7" class="open" />
      <circle cx="470" cy="90" r="7" class="closed" />
      <rect x="463" y="108" width="14" height="14" class="closed" />
      <circle cx="470" cy="140" r="7" class="closed" />
      <circle cx="470" cy="215" r="7" class="open" />
      <circle cx="640" cy="110" r="7" class="closed" />
      <rect x="633" y="188" width="14" height="14" class="open" />
      <g class="label left">
        <text x="55" y="60">A130: {{ formatNumber(lang, 143.3) }} kV</text><text x="55" y="270">C130: {{ texts.storfors.noVoltage }}</text>
        <text x="145" y="119">AL7-S</text><text x="145" y="219">AL7-C130-F</text><text x="315" y="119">AL8-S</text><text x="315" y="219">AL8-C130-F</text>
        <text x="485" y="119">G1-S</text><text x="485" y="219">G1-C130-F</text><text x="655" y="199">AC130-S</text>
        <text x="80" y="308">{{ fill(texts.storfors.line, { name: 'AL7' }) }}</text><text x="250" y="308">{{ fill(texts.storfors.line, { name: 'AL8' }) }}</text><text x="430" y="310">{{ formatNumber(lang, 343.6) }} MW</text>
      </g>
    </svg>
    <figcaption v-html="texts.storfors.caption" />
  </figure>
</template>
