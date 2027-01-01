import { readFileSync } from 'node:fs'
import { expect, it } from 'vitest'
import { files } from '../tools/logo.js'

const read = (name) => readFileSync(new URL(`../../${name}`, import.meta.url), 'utf8').replaceAll('\r\n', '\n')

it.each(files())('the file %s comes from the program', (name, text) => {
  expect(read(name)).toBe(text)
  expect(text).not.toMatch(/NaN|undefined|style=/)
})
it('the pages use the files', () => {
  expect(read('book/.vitepress/config.js')).toContain("href: '/cimnemom/icon.svg'")
})
