// Only rules that find errors. The project has no rules for the format of the code. ESLint does not read the .vue files of the book.
import js from '@eslint/js'
import globals from 'globals'

export default [
  { ignores: ['backup/**', 'dist/**', '**/target/**', '**/node_modules/**', 'resources/**', 'book/.vitepress/cache/**'] },
  js.configs.recommended,
  {
    linterOptions: { reportUnusedDisableDirectives: 'error' },
    languageOptions: { globals: { ...globals.browser, ...globals.node } },
    // "const { [name]: _, ...others } = value" removes one member.
    rules: { 'no-unused-vars': ['error', { ignoreRestSiblings: true }] },
  },
]
