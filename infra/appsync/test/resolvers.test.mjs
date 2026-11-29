// The resolver code in ../template.yaml, run locally (see fake-appsync.mjs for what is modelled).
//   node --test infra/appsync/test/resolvers.test.mjs
import { test } from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { clock, createFakeAppSync, readTemplate } from './fake-appsync.mjs'

const NOW = Date.parse('2026-11-26T10:00:00.000Z')
clock.now = () => NOW
const tick = (ms = 1000) => {
  const t = clock.now() + ms
  clock.now = () => t
}

const MARK = 'mutation($input: AttendanceInput!) { markAttendance(input: $input) { clientMutationId duplicate superseded } }'
const UPSERT = `mutation($input: StudentInput!) { upsertStudent(input: $input) {
  schoolId studentId name classId className gender admissionNo status consent nameSimulated version existed updatedAt } }`
const mark = (over = {}) => ({
  schoolId: 'SCH01', studentId: 'SCH01-0010', classId: 'SCH01-F1', date: '2026-11-26', status: 'PRESENT',
  captureMethod: 'QR', capturedAt: '2026-11-26T08:00:00.500Z', clientMutationId: 'm1', syncAttemptCount: 0, ...over,
})
const learner = (over = {}) => ({ schoolId: 'SCH01', studentId: 'SCH01-0010', name: 'Amina', classId: 'SCH01-F1', ...over })

async function fresh(options) {
  const s = await createFakeAppSync(options)
  const run = (query, variables) => s.execute({ query, variables })
  const ok = (query, variables) => {
    const r = run(query, variables)
    assert.equal(r.errors, undefined, JSON.stringify(r.errors))
    return r.data
  }
  /** Puts learners (and their class) straight into the tables, so marks for them are accepted. */
  const enrol = (...ids) => {
    for (const studentId of ids) {
      const schoolId = studentId.split('-')[0]
      const classId = `${schoolId}-F1`
      s.store.data.ClassesTable.set(JSON.stringify([schoolId, classId]), { schoolId, classId, name: 'Form 1', form: 1, stream: '' })
      s.store.data.StudentsTable.set(JSON.stringify([schoolId, studentId]), { schoolId, studentId, classId, name: studentId, updatedAt: 'x' })
    }
  }
  return { s, run, ok, enrol, stored: () => s.store.items('AttendanceTable') }
}

test('template: fits the inline limit, keeps the deployed resources and uses no forbidden syntax', () => {
  const text = readFileSync(new URL('../template.yaml', import.meta.url), 'utf8')
  assert.ok(Buffer.byteLength(text) <= 51_200, `${Buffer.byteLength(text)} bytes`)
  const t = readTemplate(text)
  assert.equal(t.tables.StudentsTable.name, 'connected-students')
  for (const id of ['StudentsTable', 'DataRole', 'Api', 'ApiKey', 'Schema', 'DataSource', 'UpsertStudent', 'ListStudents']) {
    assert.match(text, new RegExp(`^  ${id}:$`, 'm'))
  }
  assert.match(text, /^ {2}ApiKeyExpires:$/m)
  // a scan, not the real APPSYNC_JS linter
  const forbidden = [/\btry\b/, /\bcatch\b/, /\bthrow\b/, /\bwhile\b/, /\bfor\s*\([^)]*;/, /\+\+|--(?!-)/, /\bcontinue\b/, /\basync\b|\bawait\b/, /\bnew\s+[A-Z]/, /\bclass\s+\w+\s*\{/, /(?:[=(,:]\s*)\/(?![/*])[^\n]*\/[gimsuy]*/]
  for (const r of [...t.resolvers, ...Object.values(t.functions)]) {
    const code = r.code.replace(/\/\/.*$/gm, '').replace(/'(?:[^'\\\n]|\\.)*'/g, "''")
    for (const f of forbidden) assert.doesNotMatch(code, f, r.id)
    assert.ok(r.code.length < 32_000)
  }
})

test('role: only the needed actions, each on one table or the one index', () => {
  const grants = readTemplate().grants.map((g) => `${g.action.replace('dynamodb:', '')} ${g.table}${g.index ? `/${g.index}` : ''}`)
  assert.deepEqual(grants.sort(), [
    'GetItem AttendanceTable', 'GetItem ClassesTable', 'GetItem StudentsTable', 'PutItem AttendanceTable', 'PutItem ClassesTable',
    'Query AttendanceTable/changes', 'Query ClassesTable', 'Query StudentsTable', 'UpdateItem StudentsTable',
  ])
})

test('markAttendance: newest capturedAt wins; repeats and older marks succeed without changing anything', async () => {
  for (const omitConflictItem of [false, true]) {
    clock.now = () => NOW
    const { ok, stored, enrol } = await fresh({ omitConflictItem })
    enrol('SCH01-0010')
    const send = (m) => ok(MARK, { input: m }).markAttendance
    assert.deepEqual(send(mark()), { clientMutationId: 'm1', duplicate: false, superseded: false })
    const first = structuredClone(stored())
    tick()
    // the same mutation again (its attempt count has moved on)
    assert.deepEqual(send(mark({ syncAttemptCount: 3 })), { clientMutationId: 'm1', duplicate: true, superseded: false })
    assert.deepEqual(stored(), first)
    // older, written without milliseconds: must not win by text comparison
    const older = send(mark({ clientMutationId: 'm0', status: 'ABSENT', capturedAt: '2026-11-26T08:00:00Z' }))
    assert.deepEqual(older, { clientMutationId: 'm0', duplicate: false, superseded: true })
    // the same instant, another mutation: the stored one stays
    assert.equal(send(mark({ clientMutationId: 'm-same', status: 'ABSENT' })).superseded, true)
    assert.deepEqual(stored(), first)
    tick()
    assert.deepEqual(send(mark({ clientMutationId: 'm2', status: 'ABSENT', capturedAt: '2026-11-26T09:00:00Z' })), {
      clientMutationId: 'm2', duplicate: false, superseded: false,
    })
    assert.equal(stored().length, 1)
    assert.equal(stored()[0].status, 'ABSENT')
    assert.ok(stored()[0].syncedAt > first[0].syncedAt && stored()[0].changeKey > first[0].changeKey)
    // the superseded first mark, sent again, changes nothing
    const again = send(mark())
    assert.equal(again.superseded || again.duplicate, true)
    assert.equal(stored()[0].clientMutationId, 'm2')
  }
  clock.now = () => NOW
})

test('markAttendance: a learner or class the school lacks is refused and nothing is stored', async () => {
  clock.now = () => NOW
  const { run, ok, stored, enrol, s } = await fresh()
  const refused = (over, type) => {
    const r = run(MARK, { input: mark(over) })
    assert.deepEqual([r.data.markAttendance, r.errors?.map((e) => e.errorType)], [null, [type]], JSON.stringify(over))
  }
  refused({}, 'UnknownStudent')
  enrol('SCH01-0010', 'SCH02-0010')
  refused({ studentId: 'SCH01-0099' }, 'UnknownStudent')
  refused({ classId: 'SCH01-F9' }, 'UnknownClass')
  assert.equal(stored().length, 0)
  assert.equal(ok(MARK, { input: mark() }).markAttendance.duplicate, false)
  assert.equal(stored().length, 1)
  // a learner gone since: even a repeat is refused, and the stored mark is untouched
  s.store.data.StudentsTable.clear()
  refused({}, 'UnknownStudent')
  assert.equal(stored().length, 1)
})

test('markAttendance: invalid input is a ValidationError on that mark only', async () => {
  const { run, stored, enrol } = await fresh()
  enrol('SCH01-0010', 'SCH01-0011')
  const bad = [
    { studentId: 'SCH02-0010' }, { studentId: 'SCH01-1#x' }, { classId: 'SCH02-F1' }, { schoolId: 'SCH 01' },
    { date: '2026-02-30' }, { date: '2025-02-29' }, { date: '26-11-2026' }, { date: '2026-11-28' },
    { status: 'HERE' }, { captureMethod: 'FACE' }, { reasonCode: 'LAZY' }, { clientMutationId: '' },
    { clientMutationId: 'x'.repeat(65) }, { capturedAt: '2019-12-31T23:59:59Z' }, { capturedAt: '2026-11-28T10:00:00Z' },
    { syncAttemptCount: -1 }, { syncAttemptCount: 1001 }, { captureDeviceId: 'a b' },
  ]
  for (const over of bad) {
    const r = run(MARK, { input: mark(over) })
    assert.equal(r.errors?.[0].errorType, 'ValidationError', JSON.stringify(over))
    assert.equal(r.data.markAttendance, null)
  }
  assert.equal(stored().length, 0)
  for (const date of ['2024-02-29', '2000-02-29', '2026-11-27']) {
    assert.equal(run(MARK, { input: mark({ date, clientMutationId: date }) }).errors, undefined, date)
  }
  // one bad alias leaves its neighbours stored and acknowledged
  const two = 'mutation($a: AttendanceInput!, $b: AttendanceInput!) { m0: markAttendance(input: $a) { clientMutationId } m1: markAttendance(input: $b) { clientMutationId } }'
  const r = run(two, { a: mark({ status: 'NO' }), b: mark({ studentId: 'SCH01-0011', clientMutationId: 'm9' }) })
  assert.equal(r.data.m0, null)
  assert.equal(r.data.m1.clientMutationId, 'm9')
  assert.deepEqual(r.errors.map((e) => e.path), [['m0']])
})

test('upsertStudent: partial writes, rising version, ifAbsent never changes a stored learner', async () => {
  clock.now = () => NOW
  const { run, ok } = await fresh()
  const send = (input) => ok(UPSERT, { input }).upsertStudent
  let s = send(learner({ gender: 'F', admissionNo: '0010', status: 'ACTIVE', ifAbsent: true }))
  assert.deepEqual([s.version, s.existed, s.name], [1, false, 'Amina'])
  tick()
  s = send(learner({ name: 'Amina B' })) // optional fields left out are kept
  assert.deepEqual([s.version, s.existed, s.name, s.gender, s.admissionNo, s.status], [2, false, 'Amina B', 'F', '0010', 'ACTIVE'])
  tick()
  s = send(learner({ name: 'Seed Name', admissionNo: '9999', gender: 'M', ifAbsent: true }))
  assert.deepEqual([s.version, s.existed, s.name, s.admissionNo, s.gender], [2, true, 'Amina B', '0010', 'F'])
  tick()
  s = send(learner({ name: 'Amina C', gender: null })) // an explicit null removes
  assert.deepEqual([s.version, s.gender, s.admissionNo], [3, null, '0010'])
  for (const over of [{ name: ' ' }, { classId: 'x'.repeat(121) }, { status: 'GONE' }, { consent: 'MAYBE' }, { admissionNo: 'x'.repeat(121) }]) {
    assert.equal(run(UPSERT, { input: learner(over) }).errors[0].errorType, 'ValidationError', JSON.stringify(over))
  }
})

test('upsertStudent: the request the earlier app sends still works', async () => {
  const { ok, s } = await fresh()
  const old = 'mutation UpsertStudent($input: StudentInput!) { upsertStudent(input: $input) { schoolId studentId updatedAt } }'
  const input = { schoolId: 'SCH01', studentId: 'LOC-abc-1', name: 'Old', classId: '7', className: 'Form 1' }
  assert.equal(ok(old, { input }).upsertStudent.studentId, 'LOC-abc-1')
  // an item written by the earlier template has no version: ifAbsent gives it one and keeps the rest
  const row = s.store.items('StudentsTable')[0]
  delete row.version
  tick()
  const r = ok(UPSERT, { input: { ...input, name: 'Other', ifAbsent: true } }).upsertStudent
  assert.deepEqual([r.name, r.version, r.existed], ['Old', 1, true])
})

test('classes and the change feed: paginated, per school, ordered by when stored', async () => {
  clock.now = () => NOW
  const { ok, run, enrol } = await fresh({ pageCap: 2 })
  enrol('SCH01-0001', 'SCH01-0002', 'SCH01-0003', 'SCH02-0001')
  const upsertClass = 'mutation($input: ClassInput!) { upsertClass(input: $input) { schoolId classId name form stream } }'
  for (const n of [1, 2, 3]) ok(upsertClass, { input: { schoolId: 'SCH01', classId: `SCH01-F${n}`, name: `Form ${n}`, form: n } })
  assert.equal(run(upsertClass, { input: { schoolId: 'SCH01', classId: 'SCH02-F1', name: 'x', form: 1 } }).errors[0].errorType, 'ValidationError')
  const list = 'query($s: ID!, $t: String) { listClasses(schoolId: $s, nextToken: $t) { items { classId } nextToken } }'
  const a = ok(list, { s: 'SCH01' }).listClasses
  const b = ok(list, { s: 'SCH01', t: a.nextToken }).listClasses
  assert.deepEqual([...a.items, ...b.items].map((c) => c.classId), ['SCH01-F1', 'SCH01-F2', 'SCH01-F3'])
  assert.equal(b.nextToken, null)

  for (const [n, id] of [['1', 'SCH01-0003'], ['2', 'SCH01-0001'], ['3', 'SCH01-0002']]) {
    tick()
    ok(MARK, { input: mark({ studentId: id, clientMutationId: n }) })
  }
  ok(MARK, { input: mark({ schoolId: 'SCH02', studentId: 'SCH02-0001', classId: 'SCH02-F1', clientMutationId: 'other' }) })
  const feed = `query($s: ID!, $after: String) { listAttendanceChanges(schoolId: $s, after: $after) {
    items { studentId changeKey syncedAt clientMutationId captureDeviceId } nextToken } }`
  const first = ok(feed, { s: 'SCH01' }).listAttendanceChanges
  assert.deepEqual(first.items.map((x) => x.clientMutationId), ['1', '2'])
  assert.ok(first.nextToken)
  const rest = ok(feed, { s: 'SCH01', after: first.items[1].changeKey }).listAttendanceChanges
  assert.deepEqual(rest.items.map((x) => x.clientMutationId), ['3'])
})

test('the API key is required', async () => {
  const s = await createFakeAppSync()
  await s.listen()
  const r = await fetch(s.url, { method: 'POST', headers: { 'x-api-key': 'wrong' }, body: JSON.stringify({ query: 'query { x }' }) })
  assert.equal(r.status, 401)
  s.close()
})
