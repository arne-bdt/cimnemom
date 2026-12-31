// Only rules that find errors. The project has no rules for the format of the code. ESLint does not read the .vue files of the book.
import js from '@eslint/js'
import svelte from 'eslint-plugin-svelte'
import globals from 'globals'

/** The components with a list without a key. The lists only show data. Their rows have no state of the user that can go to an incorrect row. */
const LISTS = [
  'packages/drawing/Picture', 'pages/{Context,Files,History,Object,Permissions,Rules,Studies,Validation}',
  'parts/{BrokenLinks,CsvFiles,ExternalNames,Findings,GateTimes,ProposalList,StepResults,Table,Values}',
].map((name) => `src/ui/${name}.svelte`)
/** These files replace a Set or a Map after each change, or no page shows it directly. Thus they do not need the reactive classes. */
const COLLECTIONS = ['src/ui/lib/{cut,imports,terms}.svelte.js', 'src/ui/pages/{Drawing,Edit,Generate,History,Many,Structure,Validation}.svelte', 'src/ui/parts/{Card,GridState}.svelte']
/** The pages where the text of a field must stay after a reload. */
const FIELDS = ['src/ui/pages/{Many,Objects}.svelte', 'src/ui/parts/ChangeTable.svelte']

export default [
  { ignores: ['backups/', 'dist/**', '**/node_modules/**', 'resources/**', 'src/book/.vitepress/cache/**', 'tests/nmm/resources/**'] },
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
    },
  },
  // An IRI must not contain these control characters. The expression finds them.
  { files: ['src/ui/packages/cim/queries.js'], rules: { 'no-control-regex': 'off' } },
  { files: LISTS, rules: { 'svelte/require-each-key': 'off' } },
  { files: COLLECTIONS, rules: { 'svelte/prefer-svelte-reactivity': 'off' } },
  // The effect copies the search text only if the address has a new one.
  { files: FIELDS, rules: { 'svelte/prefer-writable-derived': 'off' } },
]
