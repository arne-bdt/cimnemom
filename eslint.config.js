// Only rules that find errors. The project has no rules for the format of the code. ESLint does not read the .vue files of the book.
import js from '@eslint/js'
import svelte from 'eslint-plugin-svelte'
import globals from 'globals'

/** The pages where the text of a field must stay after a reload. */
const FIELDS = ['src/ui/pages/Many.svelte', 'src/ui/pages/Objects.svelte', 'src/ui/parts/ChangeTable.svelte']

export default [
  { ignores: ['dist/**', '**/node_modules/**', 'resources/**', 'src/book/.vitepress/cache/**', 'tests/nmm/resources/**'] },
  js.configs.recommended,
  ...svelte.configs.recommended,
  {
    linterOptions: { reportUnusedDisableDirectives: 'error' },
    languageOptions: { globals: { ...globals.browser, ...globals.node } },
    rules: {
      // "const { [name]: _, ...others } = value" removes one member.
      'no-unused-vars': ['error', { ignoreRestSiblings: true }],
      // A matter of style: {' '} keeps a space that Svelte removes at the edge of a block.
      'svelte/no-useless-mustaches': 'off',
      // The pages make a new Set or Map for each change, thus they do not need the reactive classes.
      'svelte/prefer-svelte-reactivity': 'off',
      // The lists without a key only show their data. Their rows have no state of the user that can go to an incorrect row.
      'svelte/require-each-key': 'off',
    },
  },
  // An IRI must not contain these control characters. The expression finds them.
  { files: ['src/ui/packages/cim/queries.js'], rules: { 'no-control-regex': 'off' } },
  // The effect copies the search text only if the address has a new one.
  { files: FIELDS, rules: { 'svelte/prefer-writable-derived': 'off' } },
]
