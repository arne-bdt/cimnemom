<script setup>
import { useData, withBase } from 'vitepress'
import DefaultTheme from 'vitepress/theme'
import { computed } from 'vue'
import { issueAddress, useTexts } from './texts.js'

const { page } = useData()
const { lang, texts } = useTexts()
const translated = computed(() => lang.value !== 'en')
const original = computed(() => withBase(`/${page.value.relativePath.slice(3).replace(/(^|\/)index\.md$/, '$1').replace(/\.md$/, '.html')}`))
const issue = computed(() => issueAddress(page.value.address))
</script>

<template>
  <DefaultTheme.Layout>
    <template #doc-before>
      <aside v-if="translated" class="translation-note">
        <p v-if="page.outdated" class="newer"><strong>{{ texts.note.newer }}</strong></p>
        <p>
          {{ texts.note.translated }} <a :href="original" hreflang="en">{{ texts.note.original }}</a>.
          {{ texts.note.remark }} <a :href="issue" target="_blank" rel="noreferrer">{{ texts.note.write }}</a>.
        </p>
      </aside>
    </template>
    <template #doc-footer-before>
      <p v-if="!translated" class="remark">{{ texts.note.remark }} <a :href="issue" target="_blank" rel="noreferrer">{{ texts.note.write }}</a>.</p>
    </template>
  </DefaultTheme.Layout>
</template>
