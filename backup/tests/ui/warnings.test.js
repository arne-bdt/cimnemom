import { readFileSync, readdirSync } from 'node:fs'
import { expect, it } from 'vitest'

const root = new URL('../../src/ui/', import.meta.url)
const files = ['pages', 'parts'].flatMap((folder) => readdirSync(new URL(folder, root)).filter((name) => name.endsWith('.svelte')).map((name) => `${folder}/${name}`))

// [utest->dsn~ui-short-text~1]
it('shows a warning about internal data without a click', () => {
  const places = files.flatMap((file) => {
    let depth = 0
    return [...readFileSync(new URL(file, root), 'utf8').matchAll(/<details\b|<\/details>|contains? (?:the )?internal data/g)].flatMap(([text]) => {
      if (text === '<details') depth++
      else if (text === '</details>') depth--
      else return [`${file}${depth ? ' in a closed part' : ''}`]
      return []
    })
  })
  expect(places).toContain('parts/CsvFiles.svelte')
  expect(places).toContain('pages/Validation.svelte')
  expect(places.filter((place) => place.endsWith('closed part'))).toEqual([])
})
