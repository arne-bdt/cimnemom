<script setup>
import { computed } from 'vue'
import { STORFORS } from '../../../lib/grid-facts.js'
import { fill, formatNumber } from '../../../lib/texts/index.js'
import { useTexts } from '../texts.js'
import StorforsStation from './StorforsStation.vue'

const { lang, texts } = useTexts()
const t = computed(() => texts.value.storfors)
const values = computed(() => ({ voltage: formatNumber(lang.value, STORFORS.voltage), power: formatNumber(lang.value, STORFORS.power) }))
</script>

<template>
  <figure class="book-graphic station">
    <StorforsStation role="img" :aria-label="fill(t.label, values)" :busbars="[`A130: ${values.voltage} kV`, `C130: ${t.noVoltage}`]"
      :lines="['AL7', 'AL8'].map((name) => fill(t.line, { name }))" :generator="`G1: ${values.power} MW`" />
    <figcaption v-html="t.caption" />
  </figure>
</template>
