<script setup>
import { computed, ref } from 'vue'
import { counted, fill, formatNumber } from '../../../lib/texts/index.js'
import { busesOf, NODES, SWITCHES } from '../../../lib/topology.js'
import { useTexts } from '../texts.js'
import StorforsStation from './StorforsStation.vue'

// [impl->dsn~book-bus-finder~1]
const { lang, texts } = useTexts()
const t = computed(() => texts.value.busFinder)
const switches = ref(SWITCHES)
/** The name of the last switch that the reader operated. */
const last = ref()
const buses = computed(() => busesOf(NODES, switches.value))
const members = computed(() => [...new Set(buses.value.values())].map((bus) => ({ bus, names: NODES.filter((node) => buses.value.get(node) === bus).join(', ') })))
const summary = computed(() => fill(t.value.result, { nodes: formatNumber(lang.value, NODES.length), buses: counted(lang.value, t.value.buses, members.value.length) }))
const describe = ({ name, breaker, open }) => `${name}, ${breaker ? t.value.breaker : t.value.disconnector}, ${open ? t.value.open : t.value.closed}`
const state = computed(() => {
  const item = switches.value.find(({ name }) => name === last.value)
  return item && fill(item.open ? t.value.isOpen : t.value.isClosed, { name: item.name.replace('AT131_', '') })
})
function toggle({ name }) {
  switches.value = switches.value.map((item) => (item.name === name ? { ...item, open: !item.open } : item))
  last.value = name
}
function reset() {
  switches.value = SWITCHES
  last.value = undefined
}
</script>

<template>
  <figure class="book-graphic station">
    <StorforsStation role="group" :aria-label="fill(t.label, { switches: SWITCHES.length, nodes: NODES.length })" :switches="switches" :buses="buses" :describe="describe" :first="last ? undefined : 'AT131_AC130-S'" @toggle="toggle" />
    <div class="readout">
      <!-- The two texts have the same place, thus nothing moves when one replaces the other. -->
      <p aria-live="polite"><strong>{{ summary }}</strong><span :class="{ hidden: state }">{{ t.hint }}</span><span :class="{ hidden: !state }">{{ state }}</span></p>
      <button type="button" @click="reset">{{ t.reset }}</button>
    </div>
    <ul class="visually-hidden"><li v-for="item in members" :key="item.bus">{{ fill(t.bus, item) }}</li></ul>
    <figcaption v-html="t.caption" />
  </figure>
</template>
