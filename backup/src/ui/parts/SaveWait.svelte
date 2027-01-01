<script>
  import { isSavingBranch, pause } from '../lib/saving.js'
  /** Tells why an action needs some time: it waits until the server saved the last import into the branch. */
  let { dataset, branch, isBusy } = $props()
  const FIRST = 1000
  const AGAIN = 3000
  let isSaving = $state(false)
  $effect(() => {
    isSaving = false
    if (!isBusy || !branch) return
    const [base, name, request] = [`/${encodeURIComponent(dataset)}`, branch, new AbortController()]
    const watch = async () => {
      for (let time = FIRST; ; time = AGAIN) {
        await pause(time, request.signal)
        isSaving = await isSavingBranch(base, name, request.signal)
      }
    }
    // Without this notice, the action itself still tells its result.
    watch().catch(() => { if (!request.signal.aborted) isSaving = false })
    return () => request.abort()
  })
</script>

<span role="status">{#if isSaving}The server saves the last import into {branch}. Your action continues after that.{/if}</span>
