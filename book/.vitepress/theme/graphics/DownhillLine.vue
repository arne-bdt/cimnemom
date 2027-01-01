<script setup>
import { withBase } from 'vitepress'
import { computed } from 'vue'
import { CL1 } from '../../../lib/grid-facts.js'
import { fill } from '../../../lib/texts/index.js'
import { useTexts } from '../texts.js'

const { lang, texts } = useTexts()
const t = computed(() => texts.value.downhill)
const format = (value, options) => new Intl.NumberFormat(lang.value, { maximumFractionDigits: 3, ...options }).format(value).replace('-', '−')
const degrees = computed(() => CL1.angles.map((angle) => format(angle, { maximumFractionDigits: 1 })))
const power = computed(() => CL1.power.map((value) => format(value, { signDisplay: 'always' })))
const values = computed(() => ({
  from: CL1.from, to: CL1.to, high: degrees.value[0], low: degrees.value[1], into: format(CL1.power[0]), out: format(-CL1.power[1]), losses: format(CL1.losses),
  // An oven with 3 kW.
  ovens: format((CL1.losses * 1000) / 3, { maximumSignificantDigits: 2 }),
}))
/** The height is true to scale: 10 units for one degree. */
const [high, low] = CL1.angles.map((angle) => 270 - angle * 10)
const slope = (x) => high + ((low - high) * (x - 110)) / 300
const TURN = (Math.atan2(low - high, 300) * 180) / Math.PI
const POLES = [190, 270, 350]
const TOPS = [[96, high - 34], ...POLES.map((x) => [x, slope(x) - 48]), [424, low - 34]]
const WIRE = TOPS.slice(1).map(([x, y], i) => { const [a, b] = TOPS[i]; return `M${a} ${b}Q${(a + x) / 2} ${(b + y) / 2 + 22} ${x} ${y}` }).join('')
const HILL = `M10 ${high}H110L410 ${low}H510V270H10Z`
const BUN = slope(270) - 84
</script>

<template>
  <figure class="book-graphic medium">
    <svg viewBox="4 44 512 296" role="img" :aria-label="fill(t.label, values)">
      <path :d="HILL" class="hill" />
      <path d="M10 270H510" class="zero" /><text x="260" y="288" class="quiet">{{ t.zero }}</text>
      <path :d="`M30 268V${high + 4}m-4 7l4 -7l4 7M490 268V${low + 4}m-4 7l4 -7l4 7`" class="measure" />
      <text x="42" :y="(270 + high) / 2 + 4" class="left strong">{{ degrees[0] }}°</text><text x="480" :y="(270 + low) / 2 + 6" class="right strong">{{ degrees[1] }}°</text>
      <!-- The line and its towers -->
      <path v-for="x in POLES" :key="x" :d="`M${x - 9} ${slope(x) - 2}L${x} ${slope(x) - 56}L${x + 9} ${slope(x) + 6}M${x - 11} ${slope(x) - 48}H${x + 11}M${x - 6} ${slope(x) - 20}H${x + 6}`" class="wire" />
      <path :d="WIRE" class="wire" /><text x="150" :y="high - 30" class="strong">CL1</text>
      <!-- The substations -->
      <g v-for="[x, y, name] in [[68, high, CL1.from], [452, low, CL1.to]]" :key="name">
        <path :d="`M${x - 28} ${y}V${y - 34}L${x} ${y - 52}L${x + 28} ${y - 34}V${y}Z`" class="house" /><path :d="`M${x - 15} ${y - 22}H${x + 15}`" class="bar" />
        <path :d="`M${x - 8} ${y - 22}V${y - 6}M${x + 8} ${y - 22}V${y - 6}`" class="wire" /><text :x="x" :y="y - 62" class="strong">{{ name }}</text>
      </g>
      <!-- The power goes down along the line. -->
      <g v-for="x in [148, 230, 310, 386]" :key="x" :transform="`translate(${x} ${slope(x) - 17}) rotate(${TURN})`"><path d="M-16 0H14M6 -7L14 0L6 7" class="flow" /></g>
      <!-- The losses bake a bun. -->
      <image x="248" :y="BUN - 22" width="44" height="44" :href="withBase('/icon.svg')" />
      <path v-for="x in [255, 270, 285]" :key="x" :d="`M${x} ${BUN - 28}q-6 -6 0 -12t0 -12`" class="steam" />
      <text x="302" :y="BUN - 6" class="left strong">{{ values.losses }} MW</text><text x="302" :y="BUN + 14" class="left">{{ t.heat }}</text>
      <!-- The two values of the table -->
      <text x="10" y="312" class="left strong">{{ power[0] }} MW</text><text x="10" y="332" class="left">{{ t.end1 }}</text>
      <text x="510" y="312" class="right strong">{{ power[1] }} MW</text><text x="510" y="332" class="right">{{ t.end2 }}</text>
    </svg>
    <figcaption v-html="fill(t.caption, values)" />
  </figure>
</template>
