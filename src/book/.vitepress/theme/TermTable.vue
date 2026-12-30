<script setup>
import { computed, ref } from 'vue'
import { fill, formatNumber } from '../../lib/texts/index.js'
import { filterTerms } from '../../lib/terms.js'
import { useTexts } from './texts.js'

// Without the file, the table is empty and the build does not stop.
const [terms = []] = Object.values(import.meta.glob('../../terms.json', { eager: true, import: 'default' }))
const LANGUAGES = { en: 'English', de: 'Deutsch', nl: 'Nederlands', fr: 'Français' }
const { lang, texts } = useTexts()
const filter = ref('')
const found = computed(() => filterTerms(terms, filter.value))
const count = computed(() => fill(texts.value.termTable.count, { count: formatNumber(lang.value, found.value.length), all: formatNumber(lang.value, terms.length) }))
/** The first source has a title. The other sources belong to one language. */
const linksOf = ({ source, sourceTitle, moreSources = {} }) => [
  ...source ? [{ address: source, title: sourceTitle || texts.value.termTable.source }] : [],
  ...Object.entries(moreSources).map(([key, address]) => ({ address, title: LANGUAGES[key] }))
]
</script>

<template>
  <div class="term-table">
    <div class="filter">
      <input v-model="filter" type="search" :placeholder="texts.termTable.filter" :aria-label="texts.termTable.filter">
      <span aria-live="polite">{{ count }}</span>
    </div>
    <p v-if="found.length === 0">{{ texts.termTable.none }}</p>
    <table v-else tabindex="0">
      <thead>
        <tr><th v-for="(label, key) in LANGUAGES" :key="key" scope="col" :lang="key">{{ label }}</th></tr>
      </thead>
      <tbody v-for="term in found" :key="`${term.en} ${term.de}`">
        <tr>
          <td v-for="(label, key) in LANGUAGES" :key="key" :lang="key">{{ term[key] }}</td>
        </tr>
        <tr v-if="term.note || linksOf(term).length" class="note">
          <td :colspan="Object.keys(LANGUAGES).length">
            <span lang="en">{{ term.note }}</span>
            <template v-for="({ address, title }, i) in linksOf(term)" :key="address">{{ i ? ', ' : ' ' }}<a :href="address" target="_blank" rel="noreferrer">{{ title }}</a></template>
          </td>
        </tr>
      </tbody>
    </table>
  </div>
</template>
