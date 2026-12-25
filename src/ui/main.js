import { mount } from 'svelte'
import 'carbon-components-svelte/css/all.css'
import './style.css'
import App from './App.svelte'

const dark = matchMedia('(prefers-color-scheme: dark)')
const setTheme = () => document.documentElement.setAttribute('theme', dark.matches ? 'g100' : 'white')
dark.addEventListener('change', setTheme)
setTheme()

mount(App, { target: document.getElementById('app') })
