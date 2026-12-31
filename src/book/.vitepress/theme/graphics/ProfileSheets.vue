<script setup>
import { computed } from 'vue'
import { HAMMARVATTNET } from '../../../lib/grid-facts.js'
import { fill, formatNumber } from '../../../lib/texts/index.js'
import { useTexts } from '../texts.js'

const { lang, texts } = useTexts()
const t = computed(() => texts.value.sheets)
const values = computed(() => Object.fromEntries(Object.entries(HAMMARVATTNET).map(([name, value]) => [name, formatNumber(lang.value, value)])))
const KEYS = ['EQ', 'SSH', 'TP', 'SV']
/** A sheet lies on a table: a point of the flat drawing (244 x 100) becomes a point of the picture. */
const at = (x, y) => [3 + x + (100 - y) * 0.42, 10 + y * 0.86]
const line = (...points) => `M${points.map(([x, y]) => at(x, y).map((v) => v.toFixed(1)).join(' ')).join('L')}`
const SHEET = `${line([0, 0], [244, 0], [244, 100], [0, 100])}Z`
/** The parts of the station that are one bus: everything up to the winding of the transformer. */
const BUSES = [[8, 90], [102, 236]].map(([x1, x2]) => `${line([x1, 9], [x2, 9], [x2, 89], [x1, 89])}Z`)
const GRID = [line([10, 32], [64, 32]), line([10, 72], [64, 72]), line([64, 50], [128, 50]), line([128, 32], [166, 32]), line([128, 72], [160, 72])].join('')
const BARS = [line([64, 10], [64, 90]), line([128, 10], [128, 90])].join('')
const SWITCHES = [[38, 32], [38, 72], [79, 50], [113, 50], [146, 32], [140, 72]].map(([x, y]) => at(x, y))
const [coil, generator, load, high, low, needle] = [[96, 50], [166, 32], [160, 72], [64, 50], [128, 50], [151, 72]].map(([x, y]) => at(x, y))
/** The values of the machines stand on the right of them. */
const RIGHT = 11
const GAP = 118
</script>

<template>
  <figure class="book-graphic">
    <div class="stack">
      <svg viewBox="0 0 292 470" role="img" :aria-label="fill(t.label, values)">
        <g v-for="(key, index) in KEYS" :key="key" :transform="`translate(0 ${GAP * index})`">
          <path :d="SHEET" class="sheet" />
          <template v-if="key === 'TP'"><path v-for="bus in BUSES" :key="bus" :d="bus" class="blob" /></template>
          <path :d="GRID" class="wire" :class="{ faint: key !== 'EQ' }" /><path :d="BARS" class="bar thin" :class="{ faint: key === 'SSH' || key === 'SV' }" />
          <g :class="{ faint: key !== 'EQ' }">
            <circle :cx="coil[0] - 5" :cy="coil[1]" r="7" class="device" /><circle :cx="coil[0] + 5" :cy="coil[1]" r="7" class="device" />
            <circle :cx="generator[0]" :cy="generator[1]" r="8" class="device" /><path :d="`M${load[0] - 6} ${load[1] - 4}h12l-6 11z`" class="load" />
          </g>
          <template v-if="key === 'EQ' || key === 'SSH'"><rect v-for="[x, y] in SWITCHES" :key="`${x} ${y}`" :x="x - 4.5" :y="y - 4.5" width="9" height="9" :class="key === 'SSH' ? 'closed' : 'unknown'" /></template>
          <template v-if="key === 'SSH'">
            <text :x="generator[0] + RIGHT" :y="generator[1] + 4.5" class="value left">{{ values.generation }} MW</text><text :x="load[0] + RIGHT" :y="load[1] + 6" class="value left">{{ values.load }} MW</text>
          </template>
          <template v-if="key === 'SV'">
            <text :x="high[0] - 5" :y="high[1] + 4.5" class="value right">{{ values.high }} kV</text><text :x="needle[0] + 16" :y="low[1] + 4.5" class="value left">{{ values.low }} kV</text>
            <path :d="`M${coil[0] + 18} ${coil[1]}h-34m7 -6l-7 6l7 6`" class="flow" /><text :x="coil[0] - 9" :y="coil[1] + 23" class="value">{{ values.flow }} MW</text>
          </template>
          <circle :cx="needle[0]" :cy="needle[1]" r="3.5" class="needle-hole" />
        </g>
        <!-- The needle is visible between the sheets, and goes behind each of them. -->
        <path v-for="index in [0, 1, 2]" :key="index" :d="`M${needle[0]} ${GAP * index + 97}V${GAP * (index + 1) + needle[1]}`" class="needle" />
        <path :d="`M${needle[0]} 0V${needle[1]}M${needle[0]} ${GAP * 3 + 97}V466`" class="needle" /><circle :cx="needle[0]" cy="4" r="4" class="needle-hole" />
      </svg>
      <ol>
        <li v-for="key in KEYS" :key="key"><p><b class="keyword">{{ key }}</b> <strong>{{ t[key].content }}</strong><small>{{ t[key].age }}</small></p></li>
      </ol>
    </div>
    <figcaption v-html="t.caption" />
  </figure>
</template>
