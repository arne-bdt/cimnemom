import 'carbon-components-svelte/css/all.css'
import { mount } from 'svelte'
import App from './App.svelte'
import './style.css'
import { startTheme } from './lib/theme.svelte.js'

startTheme()
mount(App, { target: document.getElementById('app') })
