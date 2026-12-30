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
        <tr><th v-for="(label, key) in LANGUAGES" :key="key" scope="col" :lang="key">{{ label }}</th><th scope="col">{{ texts.termTable.note }}</th></tr>
      </thead>
      <tbody>
        <tr v-for="term in found" :key="`${term.en} ${term.de}`">
          <td v-for="(label, key) in LANGUAGES" :key="key" :lang="key">{{ term[key] }}</td>
          <td>
            <span lang="en">{{ term.note }}</span>{{ ' ' }}
            <a v-if="term.source" :href="term.source" target="_blank" rel="noreferrer">{{ term.sourceTitle || texts.termTable.source }}</a>
            <template v-for="(address, key) in term.moreSources" :key="key">, <a :href="address" target="_blank" rel="noreferrer">{{ LANGUAGES[key] }}</a></template>
          </td>
        </tr>
      </tbody>
    </table>
  </div>
</template>
