<script>
  import Marks from './Marks.svelte'
</script>

<ul class="legend">
  <li><Marks marks={[{ type: 'edited' }]} /> The data changed after its last import or export.</li>
  <li><Marks marks={[{ type: 'outdated' }]} /> The data was made for an older version of other data.</li>
  <li><Marks marks={[{ type: 'missing' }]} /> The data needs a model that nobody imported.</li>
  <li><Marks marks={[{ type: 'note' }]} /> The data names an unknown boundary or unknown common data. The version that is valid at the scenario time takes its place.</li>
</ul>
