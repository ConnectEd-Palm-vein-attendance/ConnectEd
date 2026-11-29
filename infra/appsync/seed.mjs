#!/usr/bin/env node
// Loads the demo schools' classes and learners (the app's bundled roster) into the AppSync API.
// Needs Node 18+ and no packages. Safe to run again: classes are rewritten as they are in the file,
// and a learner already stored is left exactly as it is (ifAbsent), edits included.
//
//   APPSYNC_URL=... APPSYNC_API_KEY=... node infra/appsync/seed.mjs [path/to/rosters.json]
//
// The URL and key come from the environment only; the key is never printed.
import { readFile } from 'node:fs/promises'
import { pathToFileURL } from 'node:url'

const BATCH = 25
const UPSERT_CLASS = (i) => `c${i}: upsertClass(input: $c${i}) { classId }`
const UPSERT_STUDENT = (i) => `s${i}: upsertStudent(input: $s${i}) { studentId existed }`

export async function seed({ url, apiKey, roster, fetchImpl = fetch, retries = 5, sleep = (ms) => new Promise((r) => setTimeout(r, ms)) }) {
  /** One mutation of aliased fields; every field must succeed. Retried when the service is busy. */
  async function send(prefix, type, field, inputs) {
    const declarations = inputs.map((_, i) => `$${prefix}${i}: ${type}!`).join(', ')
    const query = `mutation Seed(${declarations}) { ${inputs.map((_, i) => field(i)).join(' ')} }`
    const variables = Object.fromEntries(inputs.map((input, i) => [`${prefix}${i}`, input]))
    for (let attempt = 0; ; attempt++) {
      let failure
      let again = true
      let wait = Math.min(1000 * 2 ** attempt, 20_000)
      try {
        const res = await fetchImpl(url, {
          method: 'POST',
          redirect: 'error',
          headers: { 'x-api-key': apiKey, 'content-type': 'application/json' },
          body: JSON.stringify({ query, variables }),
          signal: AbortSignal.timeout(30_000),
        })
        const reply = await res.json().catch(() => null)
        if (res.ok && reply && !reply.errors?.length) return reply.data
        if (res.status === 401 || res.status === 403) throw Object.assign(new Error('The API key was refused (wrong or expired).'), { final: true })
        const first = reply?.errors?.[0]
        failure = first ? `${first.errorType ?? 'error'}: ${String(first.message).slice(0, 300)}` : `HTTP ${res.status}`
        again = res.status === 429 || res.status >= 500 || !!reply?.errors?.some((e) => /Throttl|ProvisionedThroughput|LimitExceeded|InternalServer|InternalFailure/i.test(e.errorType ?? ''))
        const retryAfter = Number(res.headers.get('retry-after'))
        if (retryAfter > 0) wait = Math.min(retryAfter * 1000, 60_000)
      } catch (e) {
        if (e.final) throw e
        failure = `request failed (${e.name})`
      }
      if (!again || attempt >= retries) throw new Error(`Seeding stopped: ${failure}`)
      await sleep(wait)
    }
  }

  const out = { classes: 0, learnersAdded: 0, learnersAlreadyThere: 0 }
  for (const school of roster.schools) {
    const classes = school.classes.map((c) => ({
      schoolId: school.school_id, classId: c.class_id, name: c.name, form: c.form, stream: c.stream ?? '',
    }))
    for (let i = 0; i < classes.length; i += BATCH) await send('c', 'ClassInput', UPSERT_CLASS, classes.slice(i, i + BATCH))
    out.classes += classes.length
    const learners = school.classes.flatMap((c) =>
      c.students.map(([studentId, gender, name]) => ({
        schoolId: school.school_id,
        studentId,
        name,
        classId: c.class_id,
        className: c.name,
        ...(gender === 'F' || gender === 'M' ? { gender } : {}),
        admissionNo: studentId.split('-').pop(),
        status: 'ACTIVE',
        nameSimulated: roster.name_simulated !== false,
        ifAbsent: true,
      })),
    )
    for (let i = 0; i < learners.length; i += BATCH) {
      const data = await send('s', 'StudentInput', UPSERT_STUDENT, learners.slice(i, i + BATCH))
      for (const r of Object.values(data)) out[r.existed ? 'learnersAlreadyThere' : 'learnersAdded']++
    }
  }
  return out
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  const url = process.env.APPSYNC_URL
  const apiKey = process.env.APPSYNC_API_KEY
  if (!url || !apiKey) {
    console.error('Set APPSYNC_URL and APPSYNC_API_KEY in the environment.')
    process.exit(1)
  }
  if (!URL.canParse(url) || !/^https:\/\/|^http:\/\/(localhost|127\.0\.0\.1)[:/]/.test(url)) {
    // fixed text: a mistyped value may be the key, so it is never repeated
    console.error('APPSYNC_URL is not valid. It must be the AppSync GraphQL address, starting with https://')
    process.exit(1)
  }
  const file = process.argv[2] ?? new URL('../../android/app/src/main/assets/rosters.json', import.meta.url)
  try {
    const out = await seed({ url, apiKey, roster: JSON.parse(await readFile(file, 'utf8')) })
    console.log(`Classes written: ${out.classes}. Learners added: ${out.learnersAdded}, already there (unchanged): ${out.learnersAlreadyThere}.`)
  } catch (e) {
    console.error(e.message)
    process.exitCode = 1
  }
}
