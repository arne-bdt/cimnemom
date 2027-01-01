import { mount } from 'svelte'
import 'carbon-components-svelte/css/all.css'
// [impl->dsn~ui-text~1]
import './style.css'
import '@cimnemom/drawing/style.css'
import '@cimnemom/map/style.css'
import App from './App.svelte'
import { readAppearance, themeOf, writeAppearance } from './lib/theme.js'

const dark = matchMedia('(prefers-color-scheme: dark)')
const storage = (() => { try { return localStorage } catch { return null } })()
let appearance = readAppearance(storage)
const setTheme = () => document.documentElement.setAttribute('theme', themeOf(appearance, dark.matches))
dark.addEventListener('change', setTheme)
// A different tab of the same browser changes too.
addEventListener('storage', () => { appearance = readAppearance(storage); setTheme() })
setTheme()

const setAppearance = (value) => { appearance = value; writeAppearance(storage, value); setTheme() }
mount(App, { target: document.getElementById('app'), props: { appearance, setAppearance } })
