import { afterEach, describe, expect, it, vi } from 'vitest'
import { findingsOf, readFindings } from '../../src/ui/lib/findings.js'
import * as gates from '../../src/ui/lib/gates.js'
import * as rulelist from '../../src/ui/lib/rulelist.js'
import { newRule } from '../../src/ui/lib/rules.js'
import * as severities from '../../src/ui/lib/severities.js'
import { guard, isUnsaved } from '../../src/ui/lib/unsaved.svelte.js'

const SH = 'http://www.w3.org/ns/shacl#'
const uri = (value) => ({ type: 'uri', value })
const literal = (value) => ({ type: 'literal', value })
afterEach(() => vi.unstubAllGlobals())

// [utest->dsn~ui-severities~1]
describe('the own severities', () => {
  const entries = [{ shape: 'urn:a', severity: 'OFF', reason: 'slow', author: 'ada', time: 't' }, { shape: 'urn:b', severity: 'INFO', reason: null, author: null, time: null }]
  it('change for many rules at one time, and the others keep their reason', () => {
    const next = severities.withSeverity(entries, ['urn:b', 'urn:c'], 'WARNING', ' known problem ')
    expect(next).toEqual([entries[0], { shape: 'urn:b', severity: 'WARNING', reason: 'known problem' }, { shape: 'urn:c', severity: 'WARNING', reason: 'known problem' }])
    expect(severities.changedRules(entries, next)).toEqual(['urn:b', 'urn:c'])
  })
  it('disappear with "as published"', () => {
    const next = severities.withSeverity(entries, ['urn:a', 'urn:x'], severities.PUBLISHED, '')
    expect(next).toEqual([entries[1]])
    expect(severities.changedRules(entries, next)).toEqual(['urn:a'])
    expect(severities.changedRules(entries, [...entries].reverse())).toEqual([])
  })
  it('have a limit for all rule sets', () => {
    const many = (length) => ({ severities: Array.from({ length }) })
    expect(severities.problemOfSeverities([many(1500), many(500)])).toBe('')
    expect(severities.problemOfSeverities([many(1500), many(501)])).toContain('2,001')
  })
  it('have a name in the history and a text without a reason', () => {
    expect(severities.messageOf(['http://x#Name'], 'Gate')).toBe('Change the severity of Name in Gate')
    expect(severities.messageOf(['urn:a', 'urn:b'], 'Gate')).toBe('Change the severity of 2 rules in Gate')
    expect(severities.reasonText(entries[1])).toBe('No reason')
    expect([severities.severityText('OFF'), severities.severityText('Custom')]).toEqual(['Off', 'Custom'])
    expect(['OFF', 'INFO', 'OTHER', 'VIOLATION'].sort((a, b) => severities.levelOf(a) - severities.levelOf(b))).toEqual(['VIOLATION', 'INFO', 'OFF', 'OTHER'])
  })
})

// [utest->dsn~ui-rule-list~1]
describe('the list of all rules', () => {
  const row = (set, shape, name, message, severity) => ({ graph: uri(`cgmes:shapes:${set}`), shape: uri(shape), ...name && { name: literal(name) }, ...message && { message: literal(message) }, ...severity && { severity: uri(SH + severity) } })
  const rules = rulelist.readRuleList([row('A', 'http://x#Breaker'), row('A', 'http://x#name', 'C:10', 'The name is too long.', 'Violation'), row('B', 'http://x#name', 'C:10', 'The name is too long.', 'Violation'),
    row('B', 'http://x#r', 'C:9', '', 'Warning'), row('B', 'http://x#x', '', 'No value.')], [{ shape: uri('http://x#Breaker'), rule: uri('http://x#name') }, { shape: uri('http://x#r'), rule: uri('http://x#x') }], [{ shape: uri('http://x#r') }])
  const own = (...list) => new Map(list.map(([shape, severity]) => [shape, { shape, severity }]))
  it('names each rule one time, also if two sets contain it', () => {
    expect(rules.map(({ name, sets, published, isGroup }) => [name, sets, published, isGroup])).toEqual([['Breaker', ['A'], 'VIOLATION', true], ['C:9', ['B'], 'WARNING', false], ['C:10', ['A', 'B'], 'VIOLATION', false], ['No value.', ['B'], 'VIOLATION', false]])
  })
  it('has filters', () => {
    const find = (change, entries = own()) => rulelist.filterRules(rules, { ...rulelist.NO_RULE_FILTER, ...change }, entries).map(({ name }) => name)
    expect(find({ text: 'long c:1' })).toEqual(['C:10'])
    expect(find({ set: 'A' })).toEqual(['Breaker', 'C:10'])
    expect(find({ published: 'VIOLATION' })).toEqual(['C:10', 'No value.'])
    expect(find({ published: rulelist.GROUP })).toEqual(['Breaker'])
    expect(find({ own: 'ANY' }, own(['http://x#r', 'OFF']))).toEqual(['C:9'])
    expect(find({ own: 'INFO' }, own(['http://x#r', 'OFF']))).toEqual([])
  })
  it('tells which entries have no effect', () => {
    const rule = { ...newRule([]), profiles: false, shapes: ['A'], severities: ['http://x#old', 'http://x#r', 'http://x#name'].map((shape) => ({ shape, severity: 'INFO' })) }
    const { unknown, unused } = rulelist.withoutEffect(rule, rules)
    expect([unknown, unused].map((list) => list.map(({ shape }) => shape))).toEqual([['http://x#old'], ['http://x#r']])
    expect(rulelist.withoutEffect({ ...rule, profiles: true }, rules).unused).toEqual([])
    // The rule "name" is also in the set B, but the filter offers only the sets of the rule set.
    expect([rule, { ...rule, profiles: true }].map((item) => rulelist.setsOf(item, rules))).toEqual([['A'], ['A', 'B']])
  })
  it('knows that only "off" has an effect on a group', () => {
    expect(rulelist.offByGroup(rules, own(['http://x#Breaker', 'OFF']))).toEqual(new Map([['http://x#name', 'Breaker']]))
    expect(rulelist.offByGroup(rules, own(['http://x#Breaker', 'INFO'])).size).toBe(0)
    const count = (severity) => { const { applies, groups } = rulelist.splitSelection(rules, severity); return [applies.length, groups.length] }
    expect(['OFF', 'WARNING', severities.PUBLISHED].map(count)).toEqual([[4, 0], [3, 1], [4, 0]])
  })
  it('stays quick with 10,000 rules', () => {
    const many = rulelist.readRuleList(Array.from({ length: 10_000 }, (_, i) => row(`S${i % 50}`, `http://x#rule-${i}`, `C:${i}:Class.property`, 'The cardinality is not correct.', 'Violation')), [])
    const start = performance.now()
    for (const text of ['c', 'c:9', 'c:99', 'cardinality 77']) rulelist.filterRules(many, { ...rulelist.NO_RULE_FILTER, text }, own())
    // Usually, the four searches need less than 20 ms. The limit is for a computer with much other work.
    expect(performance.now() - start).toBeLessThan(500)
  })
})

// [utest->dsn~ui-gates~3]
describe('the status of a quality gate', () => {
  const scope = (status, more = {}) => ({ mas: ['urn:a'], scenarioTime: 't1', status, cause: null, missing: [], report: null, message: null, violations: null, warnings: null, infos: null, changed: null, sets: null, skipped: null, ...more })
  it('has a text and a symbol, and not only a color', () => {
    const all = ['PASSED', 'NOT_PASSED', 'OUT_OF_DATE', 'NOT_EXAMINED', 'RUNNING', 'LIMITED'].map(gates.statusOf)
    expect(new Set(all.map(({ text }) => text)).size).toBe(6)
    expect(new Set(all.map(({ symbol }) => symbol)).size).toBe(6)
  })
  it('tells the cause', () => {
    const numbers = { violations: 0, warnings: 2, infos: 0, sets: 14, skipped: 2, changed: 1 }
    expect(gates.detailOf(scope('PASSED', numbers))).toBe('2 warnings from 14 sets of shapes, 2 not used. An own severity applies to 1 result')
    expect(gates.detailOf(scope('NOT_PASSED', { cause: 'NO_DATA', missing: ['SSH'] }))).toBe('no data for SSH')
    expect(gates.detailOf(scope('NOT_PASSED', { cause: 'ERROR' }))).toBe('the validation gave an error')
    expect(gates.detailOf(scope('NOT_PASSED', { cause: 'ERROR', message: 'too slow' }))).toBe('the validation gave an error: too slow')
    expect(gates.detailOf(scope('NOT_PASSED', { cause: 'NO_DATA', models: ['urn:x'] }))).toBe('the dataset does not contain 1 model that this data needs')
    const objects = ['a', 'a', 'b'].map((object, i) => ({ object, neededBy: `eq${i}` }))
    expect(gates.detailOf(scope('NOT_PASSED', { cause: 'NO_DATA', models: [], objects }))).toBe('the valid boundary does not contain 2 objects that this data uses, for example a')
    expect(gates.detailOf(scope('NOT_EXAMINED', { cause: 'NO_SHAPES', missing: ['SSH'] }))).toBe('no shapes examined the data of SSH')
    // The numbers are only from the old report.
    expect(gates.detailOf(scope('OUT_OF_DATE', numbers))).toBe('the data or the rules changed after the last validation')
    expect(gates.detailOf(scope('NOT_EXAMINED', { ...numbers, cause: 'NO_SHAPES' }))).toBe('no shapes apply to this data')
    expect(gates.detailOf(scope('LIMITED'))).toBe('')
  })
  it('tells that rules are off, and which results stop the gate', () => {
    const numbers = { violations: 0, warnings: 0, infos: 3, sets: 1, skipped: 0, changed: 0, off: 4 }
    expect(gates.detailOf(scope('PASSED', numbers))).toBe('3 infos from 1 set of shapes. 4 rules are off')
    expect(gates.detailOf(scope('NOT_PASSED', { ...numbers, off: 0, cause: 'RESULTS' }), 'INFO')).toBe('3 infos from 1 set of shapes. Each result stops this gate')
    expect(gates.offText(1)).toBe('1 rule is off')
    expect(gates.offOf({ scopes: [scope('PASSED', { off: 1 }), scope('PASSED', { off: 2 }), scope('OUT_OF_DATE', { off: 9 }), scope('LIMITED')] })).toBe(2)
    expect(gates.offOf({ scopes: [] })).toBe(0)
  })
  it('can be repeated after an error of a validation', () => {
    expect([{ cause: 'ERROR', report: '1' }, { cause: 'ERROR' }, { cause: 'RESULTS', report: '1' }].map((more) => gates.canRepeat(scope('NOT_PASSED', more)))).toEqual([true, false, false])
  })
  it('is about one time: one scope for each authority, and one for all together', async () => {
    const [t1, t2] = ['2026-01-01T00:00:00Z', '2026-01-02T00:00:00Z']
    const entries = [['urn:a', t1], ['urn:b', t1], ['urn:b', t2]].map(([mas, scenarioTime]) => ({ kind: 'grid', data: { mas, scenarioTime } }))
    const asked = []
    let isPossible = true
    vi.stubGlobal('fetch', async (path) => {
      asked.push(decodeURIComponent(path))
      if (path.includes('scenarioTime') && !isPossible) return new Response('{"code":"conflict","detail":"two versions"}', { status: 409 })
      const scopes = path.includes('scenarioTime') ? [scope('PASSED', { mas: [] })] : [scope('PASSED', { scenarioTime: t1 }), scope('PASSED', { mas: ['urn:b'], scenarioTime: t1 }), scope('NOT_PASSED', { mas: ['urn:b'], scenarioTime: t2 })]
      return new Response(JSON.stringify({ gates: [{ name: 'g', status: 'NOT_PASSED', scopes }] }))
    })
    const read = async (context, more = { isTogether: true }, list = entries) => (await gates.readForContext('/d', '', context, { entries: list }, more)).gates[0]
    const authorities = async (...context) => (await read(...context)).scopes.map(({ mas }) => mas.join())
    const [first, second] = [t1, t2].map((scenarioTime) => ({ mas: [], scenarioTime }))
    expect(await authorities(first)).toEqual(['urn:a', 'urn:b', ''])
    expect(await authorities(second)).toEqual(['urn:b', ''])
    expect(asked).toEqual([`/d/gates?times=all&from=${t1}`, `/d/gates?scenarioTime=${t1}`, `/d/gates?times=all&from=${t2}`, `/d/gates?scenarioTime=${t2}`])
    asked.length = 0
    // Only the page "Validation" can validate all authorities together.
    expect(await authorities(first, { more: [gates.ALL_RULE_SETS] })).toEqual(['urn:a', 'urn:b'])
    expect(asked).toEqual([`/d/gates?times=all&from=${t1}&ruleSets=all`])
    // The status is about the selected time, and not about the later times in the answer.
    expect([(await read(first)).status, (await read(second)).status]).toEqual(['PASSED', 'NOT_PASSED'])
    asked.length = 0
    await authorities({ mas: ['urn:a'], scenarioTime: t1 })
    await authorities(first, {}, entries.slice(0, 1))
    expect(asked).toEqual([`/d/gates?mas=urn:a&scenarioTime=${t1}`, `/d/gates?mas=urn:a&scenarioTime=${t1}`])
    // The data of two authorities can need different versions of a boundary.
    isPossible = false
    expect(await authorities(first)).toEqual(['urn:a', 'urn:b'])
  })
  it('is about each authority with data at the time, also if its own scenario time is different', async () => {
    const at = (clock) => `2026-01-01T${clock}:00Z`
    const data = (mas, profile, clock, from, until) => ({ kind: 'grid', applies: { from: at(from), until: at(until) }, data: { mas, profile, scenarioTime: at(clock) } })
    // The SSH of the north applies from 14:00 to 15:00. The east changes its SV each quarter of an hour, thus no scenario time has the same data as 14:30.
    const entries = [data('north', 'SSH', '14:00', '14:00', '15:00'), data('south', 'SSH', '14:30', '14:00', '15:00'), data('east', 'SSH', '14:10', '14:10', '16:00'), data('east', 'SV', '14:15', '14:15', '14:25'), data('west', 'SSH', '10:00', '10:00', '11:00')]
    entries.push(data('east', 'TP', '14:20', '14:20', '14:28'))
    entries[2].data.scenarioTime = at('14:15')
    const asked = []
    let isDown = false
    vi.stubGlobal('fetch', async (path) => {
      asked.push(decodeURIComponent(path))
      const from = new URLSearchParams(path.split('?')[1]).get('from')
      if (!from && isDown) return new Response('{}', { status: 503 })
      const all = [scope('NOT_PASSED', { mas: ['north'], scenarioTime: at('14:00') }), scope('NOT_PASSED', { mas: ['east'], scenarioTime: at('14:15') }), scope('PASSED', { mas: ['south'], scenarioTime: at('14:30') })]
      return new Response(JSON.stringify({ gates: [{ name: 'g', status: 'NOT_PASSED', scopes: from ? all.filter((item) => item.scenarioTime >= from) : [scope('PASSED', { mas: ['east'], scenarioTime: at('14:30') })] }] }))
    })
    const read = async () => (await gates.readForContext('/d', '', { mas: [], scenarioTime: at('14:30') }, { entries })).gates[0]
    const found = await read()
    expect(found.status).toBe('NOT_PASSED')
    expect(found.scopes.map(({ mas, scenarioTime, status }) => [mas[0], scenarioTime, status]).sort()).toEqual([['east', at('14:30'), 'PASSED'], ['north', at('14:00'), 'NOT_PASSED'], ['south', at('14:30'), 'PASSED']])
    expect(asked).toEqual([`/d/gates?times=all&from=${at('14:00')}`, `/d/gates?times=all&from=${at('14:30')}`, `/d/gates?mas=east&scenarioTime=${at('14:30')}`])
    // Without an answer, the gate must not look passed.
    isDown = true
    expect((await read()).scopes.find(({ mas }) => mas[0] === 'east').status).toBe('NOT_EXAMINED')
  })
  it('is open only if a validation can change it', () => {
    const list = [scope('PASSED'), scope('OUT_OF_DATE'), scope('NOT_EXAMINED'), scope('NOT_EXAMINED', { cause: 'NO_SHAPES' }), scope('LIMITED'), scope('RUNNING')]
    expect(gates.openScopes([{ name: 'g', scopes: list }]).map((item) => item.scope.status)).toEqual(['OUT_OF_DATE', 'NOT_EXAMINED'])
    expect(gates.isRunning({ status: 'NOT_PASSED', scopes: list })).toBe(true)
  })
  it('has one row for each authority and time', () => {
    const [one, two] = [{ scopes: [scope('PASSED'), scope('PASSED', { scenarioTime: 't2' })] }, { scopes: [scope('LIMITED', { scenarioTime: 't2' })] }]
    expect(gates.gateTable([one, two]).map((row) => [row.scenarioTime, row.scopes.map((item) => item?.status ?? '')])).toEqual([['t1', ['PASSED', '']], ['t2', ['PASSED', 'LIMITED']]])
    expect(gates.contextOfGate({ mas: ['a', 'b'], scenarioTime: 't' })).toEqual([['mas', 'a'], ['mas', 'b'], ['scenarioTime', 't']])
  })
})

// [utest->dsn~ui-gate-drafts~2]
// [utest->dsn~ui-result-first~1]
describe('the text of the gates at a decision', () => {
  const scope = (status) => ({ status })
  it('names each status that is not passed', () => {
    expect(gates.openText({ gates: [{ status: 'NOT_PASSED', scopes: [scope('NOT_PASSED'), scope('PASSED'), scope('NOT_EXAMINED')] }] })).toMatch(/^Quality gates: 1 × not passed, 1 × /)
    expect(gates.openText({ gates: [{ status: 'NOT_EXAMINED', scopes: [] }] })).toMatch(/^Quality gates: 1 × /)
  })
  it('is empty only if all gates are passed', () => {
    expect(gates.openText({ gates: [{ status: 'PASSED', scopes: [scope('PASSED')] }] })).toBe('')
    expect(gates.openText(null)).toContain('loads')
    expect(gates.openText(null, new Error('no network'))).toContain('did not load')
  })
})

describe('the drafts', () => {
  const sets = [['eq', 'EQ'], ['cross', 'EQ', 'SSH'], ['ssh', 'SSH'], ['sv', 'SV'], ['mixed', 'SSH', 'SV'], ['all']].map(([name, ...profiles]) => ({ name, profiles }))
  it('select the sets by their profiles, and guess no severity', () => {
    const [flow, circuit] = gates.draftsOf(sets, [{ name: 'power-flow' }])
    expect(flow.rule).toMatchObject({ name: 'power-flow-2', title: 'Ready for power flow (draft)', gate: true, needs: ['EQ', 'SSH'], profiles: false, shapes: ['eq', 'cross', 'ssh', 'all'], severities: [], commit: 'OFF', merge: 'OFF', severity: 'VIOLATION' })
    expect([flow.problem, flow.without]).toEqual(['', ['EQBD', 'TP']])
    expect(circuit.problem).toBe('This dataset has no shapes for SC.')
    expect(circuit.rule.needs).toEqual(['EQ', 'SC', 'SSH'])
    // The switch states are in SSH.
    expect(gates.draftsOf([{ name: 'eq', profiles: ['EQ'] }, { name: 'sc', profiles: ['SC'] }], [])[1].problem).toBe('This dataset has no shapes for SSH.')
  })
})

// [utest->dsn~ui-start~5]
describe('the results on the page "Start"', () => {
  it('name each rule set that is not a gate, with its worst result', () => {
    const scope = (status, report = '1') => ({ status, report })
    const gate = (name, isGate, ...scopes) => ({ name, isGate, scopes })
    const found = gates.resultsOf({ gates: [gate('g', true, scope('NOT_PASSED')), gate('usual', false, scope('PASSED'), scope('NOT_PASSED', '2'), scope('NOT_EXAMINED', null)), gate('none', false, scope('NOT_EXAMINED', null)), gate('good', false, scope('PASSED'))] })
    expect(found.map(({ name, worst, count, all }) => [name, worst.report, count, all])).toEqual([['usual', '2', 1, 3], ['good', '1', 1, 1]])
  })
})

// [utest->dsn~ui-unsaved~3]
describe('input that is not saved', () => {
  it('belongs to the part of the page that is open', () => {
    let hasInput = false
    const stop = guard(() => hasInput)
    expect(isUnsaved()).toBe(false)
    hasInput = true
    expect(isUnsaved()).toBe(true)
    // A new part can start before the old one stops.
    const other = guard(() => true)
    stop()
    expect(isUnsaved()).toBe(true)
    other()
    expect(isUnsaved()).toBe(false)
  })
})

// [utest->dsn~ui-findings~3]
describe('the results of an object', () => {
  const text = `_:b <http://www.w3.org/1999/02/22-rdf-syntax-ns#type> <${SH}ValidationResult> .\n_:b <${SH}focusNode> <urn:a> .\n_:b <${SH}resultSeverity> <${SH}Violation> .\n_:b <${SH}sourceShape> <urn:s> .\n_:b <https://arne-bdt.github.io/cimnemom/vocabulary#shapes> <cgmes:shapes:Names> .\n`
  /** A service with reports of this commit, and with reports about the same data. */
  function serve(reports, scopes) {
    const asked = []
    vi.stubGlobal('fetch', async (path) => {
      asked.push(path)
      if (path.endsWith('/report')) return new Response(text)
      if (path.includes('/gates?')) return scopes ? new Response(JSON.stringify({ gates: [{ name: 'g', scopes }] })) : new Response('{"code":"not_found"}', { status: 404 })
      return new Response(JSON.stringify(path.includes('/validations?') ? reports : { rules: [{ shapes: 'Names', shape: 'urn:s', published: 'VIOLATION', severity: path.includes('rules=g') ? 'INFO' : 'WARNING', results: 1 }] }))
    })
    return asked
  }
  const numbers = { violations: 0, warnings: 1, infos: 0 }
  const report = { id: '1', ruleSet: 'g', status: 'CONFORMS', created: '1', ...numbers }
  const context = { mas: ['urn:m'], scenarioTime: 't' }
  it('have the severity of the rule set', async () => {
    serve([report], null)
    expect((await readFindings('/g', '1', context, 'urn:a')).findings).toMatchObject([{ severity: 'WARNING', published: 'VIOLATION', report: '1' }])
    expect(findingsOf([], 'urn:a', '1')).toEqual([])
  })
  it('come from a report of an older commit, if the data is the same', async () => {
    const asked = serve([], [{ report: '7', sets: 1, ...numbers }, { report: null, sets: null }])
    expect((await readFindings('/g', '2', context, 'urn:a')).findings).toMatchObject([{ severity: 'INFO', published: 'VIOLATION', report: '7' }])
    expect(asked).toContain('/g/gates?commit=2&ruleSets=all&mas=urn%3Am&scenarioTime=t')
    // The same rule set is not visible two times.
    serve([report], [{ report: '7', sets: 1, ...numbers }])
    expect((await readFindings('/g', '2', context, 'urn:a')).findings).toHaveLength(1)
  })
})
