// A local stand-in for the stack in ../template.yaml, for tests only. It runs the REAL resolver
// code from the template against an in-memory model of the DynamoDB operations they use, behind a
// small GraphQL endpoint that checks requests against the template's schema and the role's policy.
// It is not AWS: the APPSYNC_JS runtime, DynamoDB and AppSync's handling of a refused conditional
// write are modelled from their documentation and are unverified against the real service.
import { readFileSync } from 'node:fs'
import http from 'node:http'

const TEMPLATE = new URL('../template.yaml', import.meta.url)

class ResolverError extends Error {
  constructor(message, type) {
    super(message)
    this.type = type
  }
}

// ------------------------------------------------------------------ util stub

export const clock = { now: () => Date.now() }
const iso = (ms) => new Date(ms).toISOString()
const toValue = (v) => {
  if (v === null) return { NULL: true }
  if (typeof v === 'string') return { S: v }
  if (typeof v === 'number' && Number.isFinite(v)) return { N: String(v) }
  if (typeof v === 'boolean') return { BOOL: v }
  throw new Error(`toMapValues: unsupported value ${typeof v}`)
}
const fromValue = (a) => {
  if (a && typeof a === 'object') {
    if ('S' in a) return a.S
    if ('N' in a) return Number(a.N)
    if ('BOOL' in a) return a.BOOL
    if ('NULL' in a) return null
  }
  throw new Error('Not a DynamoDB typed value (was util.dynamodb.toMapValues used?)')
}
const plain = (map = {}) => Object.fromEntries(Object.entries(map).map(([k, v]) => [k, fromValue(v)]))

export const util = {
  error(message, type) {
    throw new ResolverError(message, type)
  },
  matches: (pattern, data) => new RegExp(`^(?:${pattern})$`).test(data),
  time: {
    nowISO8601: () => iso(clock.now()),
    nowEpochMilliSeconds: () => clock.now(),
    epochMilliSecondsToISO8601: iso,
    parseISO8601ToEpochMilliSeconds(s) {
      const ms = Date.parse(s)
      if (Number.isNaN(ms)) throw new Error(`unparseable time ${s}`)
      return ms
    },
  },
  dynamodb: { toMapValues: (o) => Object.fromEntries(Object.entries(o).map(([k, v]) => [k, toValue(v)])) },
}
globalThis.__appsyncUtil = util

// ------------------------------------------------------------------ template

/** The pieces of the template this fake needs. Line-based: it only reads the layout used there. */
export function readTemplate(text = readFileSync(TEMPLATE, 'utf8')) {
  const lines = text.replace(/\r/g, '').split('\n')
  const resources = {}
  let name = null
  let inResources = false
  for (const line of lines) {
    if (/^\S/.test(line)) inResources = line === 'Resources:'
    if (!inResources) continue
    const m = /^ {2}(\w+):\s*$/.exec(line)
    if (m) resources[(name = m[1])] = []
    else if (name) resources[name].push(line)
  }
  const block = (body, header) => {
    const at = body.findIndex((l) => l.trim() === header)
    if (at < 0) return null
    const indent = body[at].search(/\S/) + 2
    const out = []
    for (const l of body.slice(at + 1)) {
      if (l.trim() && l.search(/\S/) < indent) break
      out.push(l.slice(indent))
    }
    return out.join('\n')
  }
  const field = (body, key) => body.map((l) => new RegExp(`^\\s*${key}:\\s*(.+)$`).exec(l)?.[1]).find(Boolean)
  const tables = {}
  const sources = {}
  const resolvers = []
  const functions = {}
  let schema = ''
  for (const [id, body] of Object.entries(resources)) {
    const type = field(body, 'Type')
    if (type === 'AWS::DynamoDB::Table') {
      const keys = []
      const indexes = {}
      let index = null
      for (const l of body) {
        const i = /IndexName:\s*(\w+)/.exec(l)
        if (i) indexes[(index = i[1])] = {}
        const k = /AttributeName:\s*(\w+),\s*KeyType:\s*(HASH|RANGE)/.exec(l)
        if (k) (index ? indexes[index] : keys)[k[2] === 'HASH' ? 'hash' : 'range'] = k[1]
      }
      tables[id] = { name: field(body, 'TableName'), hash: keys.hash, range: keys.range, indexes }
    } else if (type === 'AWS::AppSync::DataSource') {
      sources[id] = /!Ref (\w+)/.exec(field(body, 'TableName'))[1]
    } else if (type === 'AWS::AppSync::GraphQLSchema') {
      schema = block(body, 'Definition: |')
    } else if (type === 'AWS::AppSync::FunctionConfiguration') {
      functions[id] = { id, source: /!GetAtt (\w+)\.Name/.exec(field(body, 'DataSourceName'))[1], code: block(body, 'Code: |') }
    } else if (type === 'AWS::AppSync::Resolver') {
      const pipeline = field(body, 'Kind') === 'PIPELINE'
      resolvers.push({
        id,
        typeName: field(body, 'TypeName'),
        fieldName: field(body, 'FieldName'),
        source: pipeline ? null : /!GetAtt (\w+)\.Name/.exec(field(body, 'DataSourceName'))[1],
        steps: pipeline ? body.map((l) => /- !GetAtt (\w+)\.FunctionId/.exec(l)?.[1]).filter(Boolean) : null,
        code: block(body, 'Code: |'),
      })
    }
  }
  // the role's statements: (actions, resource) pairs
  const grants = []
  const role = resources.DataRole.join('\n')
  for (const m of role.matchAll(/Action: \[([^\]]+)\]\s*\n\s*Resource: (.+)/g)) {
    const table = /(\w+Table)/.exec(m[2])[1]
    const index = /\/index\/(\w+)/.exec(m[2])?.[1] ?? null
    for (const a of m[1].split(',')) grants.push({ action: a.trim(), table, index })
  }
  return { tables, sources, resolvers, functions, schema, grants }
}

export async function loadResolvers(template = readTemplate()) {
  const load = async (r) => {
    const importLine = "import { util } from '@aws-appsync/utils'"
    if (!r.code.includes(importLine)) throw new Error(`${r.id}: unexpected imports`)
    const source = r.code.replace(importLine, 'const util = globalThis.__appsyncUtil')
    const mod = await import(`data:text/javascript,${encodeURIComponent(`${source}\n//${r.id}`)}`)
    return { ...r, request: mod.request, response: mod.response }
  }
  const out = {}
  for (const r of template.resolvers) {
    const steps = r.steps && (await Promise.all(r.steps.map((id) => load(template.functions[id]))))
    out[`${r.typeName}.${r.fieldName}`] = { ...(await load(r)), steps }
  }
  return out
}

// ------------------------------------------------------------------ DynamoDB model

const RESERVED = new Set(['name', 'status', 'date', 'key', 'version', 'form', 'stream', 'consent', 'gender', 'changes'])

function checkExpression(expressions, names = {}, values = {}) {
  const all = expressions.join(' ')
  for (const n of Object.keys(names)) if (!new RegExp(`${n}\\b`).test(all)) throw new Error(`unused expression name ${n}`)
  for (const v of Object.keys(values)) if (!new RegExp(`${v}\\b`).test(all)) throw new Error(`unused expression value ${v}`)
  for (const [, ref] of all.matchAll(/(#\w+)/g)) if (!(ref in names)) throw new Error(`undefined expression name ${ref}`)
  for (const [, ref] of all.matchAll(/(:\w+)/g)) if (!(ref in values)) throw new Error(`undefined expression value ${ref}`)
  for (const [, word] of all.matchAll(/(?<![#:\w])([A-Za-z_]\w*)/g)) if (RESERVED.has(word)) throw new Error(`reserved word ${word} used unaliased`)
}

export function createStore(template = readTemplate()) {
  const data = Object.fromEntries(Object.keys(template.tables).map((t) => [t, new Map()]))
  /** Items (by changeKey substring) not yet visible in an index: models its eventual consistency. */
  const hidden = new Set()
  const allow = (action, table, index = null) => {
    if (!template.grants.some((g) => g.action === `dynamodb:${action}` && g.table === table && g.index === index)) {
      throw new ResolverError(`not authorized to perform dynamodb:${action} on ${table}${index ? `/${index}` : ''}`, 'DynamoDB:AccessDeniedException')
    }
  }
  const keyOf = (t, item) => JSON.stringify([item[t.hash], item[t.range]])

  function execute(tableId, req, options = {}) {
    const t = template.tables[tableId]
    const rows = data[tableId]
    if (req.operation === 'GetItem') {
      allow('GetItem', tableId)
      const found = rows.get(keyOf(t, plain(req.key)))
      return { result: found ? { ...found } : null }
    }
    if (req.operation === 'PutItem') {
      allow('PutItem', tableId)
      const key = plain(req.key)
      const item = { ...plain(req.attributeValues), ...key }
      const id = keyOf(t, key)
      const current = rows.get(id)
      if (req.condition) {
        const names = req.condition.expressionNames ?? {}
        const values = plain(req.condition.expressionValues)
        checkExpression([req.condition.expression], names, values)
        const ok = req.condition.expression.split(' OR ').some((term) => {
          let m = /^attribute_not_exists\((#?\w+)\)$/.exec(term)
          if (m) return current?.[names[m[1]] ?? m[1]] === undefined
          m = /^(#?\w+) (<|<=) (:\w+)$/.exec(term)
          if (!m) throw new Error(`condition not modelled: ${term}`)
          const have = current?.[names[m[1]] ?? m[1]]
          if (have === undefined) return false
          return m[2] === '<' ? have < values[m[3]] : have <= values[m[3]]
        })
        if (!ok) {
          // AppSync then reads the item; if it already equals what was to be written, apart from
          // equalsIgnore, the write counts as done and the stored item is returned.
          allow('GetItem', tableId)
          const skip = new Set(req.condition.equalsIgnore ?? [])
          const keys = new Set([...Object.keys(item), ...Object.keys(current ?? {})])
          if (current && [...keys].every((k) => skip.has(k) || current[k] === item[k])) return { result: { ...current } }
          return {
            error: { type: 'DynamoDB:ConditionalCheckFailedException', message: 'The conditional request failed' },
            result: options.omitConflictItem ? null : current ? { ...current } : null,
          }
        }
      }
      rows.set(id, item)
      return { result: { ...item } }
    }
    if (req.operation === 'UpdateItem') {
      allow('UpdateItem', tableId)
      const key = plain(req.key)
      const id = keyOf(t, key)
      const { expression, expressionNames: names = {}, expressionValues } = req.update
      const values = plain(expressionValues)
      checkExpression([expression], names, values)
      const m = /^SET (.+?)(?: REMOVE (.+))?$/.exec(expression)
      if (!m) throw new Error(`update not modelled: ${expression}`)
      const before = rows.get(id) ?? { ...key }
      const item = { ...before }
      const attr = (n) => names[n] ?? n
      // split on the commas between assignments, not those inside if_not_exists(...)
      for (const part of m[1].split(/,\s*(?![^()]*\))/)) {
        let a = /^(#?\w+) = (:\w+)$/.exec(part)
        if (a) {
          item[attr(a[1])] = values[a[2]]
          continue
        }
        a = /^(#?\w+) = if_not_exists\((#?\w+), (:\w+)\)(?: \+ (:\w+))?$/.exec(part)
        if (!a) throw new Error(`assignment not modelled: ${part}`)
        const base = before[attr(a[2])] ?? values[a[3]]
        item[attr(a[1])] = a[4] ? base + values[a[4]] : base
      }
      for (const n of m[2]?.split(/,\s*/) ?? []) delete item[attr(n)]
      rows.set(id, item)
      return { result: { ...item } }
    }
    if (req.operation === 'Query') {
      const index = req.index ?? null
      allow('Query', tableId, index)
      const schema = index ? t.indexes[index] : t
      if (!schema) throw new Error(`no index ${index}`)
      const { expression, expressionNames: names = {}, expressionValues } = req.query
      const values = plain(expressionValues)
      checkExpression([expression], names, values)
      const m = /^(\w+) = (:\w+)(?: AND (\w+) > (:\w+))?$/.exec(expression)
      if (!m || m[1] !== schema.hash || (m[3] && m[3] !== schema.range)) throw new Error(`key condition not valid: ${expression}`)
      const order = (x) => JSON.stringify([x[schema.range], x[t.range]])
      let found = [...rows.values()]
        .filter((x) => x[schema.hash] === values[m[2]] && x[schema.range] !== undefined && (!m[3] || x[schema.range] > values[m[4]]))
        .filter((x) => !index || ![...hidden].some((h) => x[schema.range].includes(h)))
        .sort((a, b) => (order(a) < order(b) ? -1 : 1))
      if (req.nextToken) {
        const from = Buffer.from(req.nextToken, 'base64url').toString()
        found = found.filter((x) => order(x) > from)
      }
      const limit = Math.min(req.limit ?? 100, options.pageCap ?? Infinity)
      const items = found.slice(0, limit)
      const nextToken = found.length > limit ? Buffer.from(order(items.at(-1))).toString('base64url') : null
      return { result: { items: items.map((x) => ({ ...x })), nextToken } }
    }
    throw new Error(`operation not modelled: ${req.operation}`)
  }
  return { data, execute, hidden, items: (tableId) => [...data[tableId].values()] }
}

/** One resolver call: request(ctx) -> data source -> response(ctx). */
export function runResolver(resolver, template, store, args, options = {}) {
  const ctx = { args, arguments: args, stash: {}, prev: { result: {} } }
  const call = (unit) => {
    const request = unit.request(ctx)
    const { result, error } = store.execute(template.sources[unit.source], request, options)
    return unit.response({ ...ctx, result, error })
  }
  if (!resolver.steps) return call(resolver)
  // a pipeline: before handler, each function in turn (an error stops it), after handler
  ctx.prev = { result: resolver.request(ctx) }
  for (const step of resolver.steps) ctx.prev = { result: call(step) }
  return resolver.response(ctx)
}

// ------------------------------------------------------------------ schema + GraphQL

export function parseSchema(sdl) {
  const types = {}
  const text = sdl.replace(/^\s*#.*$/gm, '')
  const ref = (s) => {
    const required = s.endsWith('!')
    const inner = required ? s.slice(0, -1) : s
    return inner.startsWith('[') ? { required, list: ref(inner.slice(1, -1)) } : { required, name: inner }
  }
  for (const m of text.matchAll(/(type|input)\s+(\w+)\s*\{([^}]*)\}/g)) {
    const fields = {}
    for (const f of m[3].matchAll(/(\w+)\s*(?:\(([^)]*)\))?\s*:\s*([[\]\w!]+)/g)) {
      const args = {}
      for (const a of (f[2] ?? '').matchAll(/(\w+)\s*:\s*([[\]\w!]+)/g)) args[a[1]] = ref(a[2])
      fields[f[1]] = { type: ref(f[3]), args }
    }
    types[m[2]] = { kind: m[1], fields }
  }
  return types
}

function parseDocument(source) {
  const tokens = source.match(/\$?[A-Za-z_]\w*|-?\d+|"(?:[^"\\]|\\.)*"|[{}()[\]:!,]/g)?.filter((t) => t !== ',') ?? []
  let i = 0
  const take = (expected) => {
    const t = tokens[i++]
    if (expected && t !== expected) throw new Error(`Syntax error: expected ${expected}, got ${t}`)
    if (t === undefined) throw new Error('Syntax error: unexpected end')
    return t
  }
  const operation = take()
  if (operation !== 'query' && operation !== 'mutation') throw new Error('Only query and mutation are supported')
  if (tokens[i] !== '(' && tokens[i] !== '{') take()
  const variables = {}
  if (tokens[i] === '(') {
    take('(')
    while (tokens[i] !== ')') {
      const name = take()
      take(':')
      let type = take()
      if (tokens[i] === '!') type += take()
      variables[name] = type
    }
    take(')')
  }
  const selection = () => {
    take('{')
    const out = []
    while (tokens[i] !== '}') {
      let name = take()
      let alias = name
      if (tokens[i] === ':') {
        take(':')
        name = take()
      }
      const args = {}
      if (tokens[i] === '(') {
        take('(')
        while (tokens[i] !== ')') {
          const a = take()
          take(':')
          args[a] = take()
        }
        take(')')
      }
      out.push({ alias, name, args, fields: tokens[i] === '{' ? selection() : null })
    }
    take('}')
    return out
  }
  return { operation, variables, fields: selection() }
}

const DATE_TIME = /^\d{4}-\d\d-\d\dT\d\d:\d\d(:\d\d(\.\d{1,9})?)?(Z|[+-]\d\d:\d\d(:\d\d)?)$/
function coerce(types, type, value, where) {
  if (value === null || value === undefined) {
    if (type.required) throw new Error(`${where} must not be null`)
    return
  }
  if (type.list) return value.forEach((v, n) => coerce(types, type.list, v, `${where}[${n}]`))
  const t = type.name
  if (t === 'String' || t === 'ID') {
    if (typeof value !== 'string') throw new Error(`${where} must be a String`)
  } else if (t === 'Int') {
    if (!Number.isInteger(value)) throw new Error(`${where} must be an Int`)
  } else if (t === 'Boolean') {
    if (typeof value !== 'boolean') throw new Error(`${where} must be a Boolean`)
  } else if (t === 'AWSDateTime') {
    if (typeof value !== 'string' || !DATE_TIME.test(value)) throw new Error(`${where} is not an AWSDateTime`)
  } else {
    const input = types[t]
    if (input?.kind !== 'input') throw new Error(`${where}: unknown input type ${t}`)
    for (const k of Object.keys(value)) if (!input.fields[k]) throw new Error(`${where} has unknown field ${k}`)
    for (const [k, f] of Object.entries(input.fields)) coerce(types, f.type, value[k], `${where}.${k}`)
  }
}

function checkSelection(types, type, fields) {
  const name = type.list ? type.list.name : type.name
  if (!types[name]) {
    if (fields) throw new Error(`${name} has no sub-fields`)
    return
  }
  if (!fields) throw new Error(`Sub-fields of ${name} must be selected`)
  for (const f of fields) {
    const def = types[name].fields[f.name]
    if (!def) throw new Error(`Field '${f.name}' in type '${name}' is undefined`)
    checkSelection(types, def.type, f.fields)
  }
}

function project(types, type, value, fields) {
  if (value === null || value === undefined) {
    if (type.required) throw new Error('Cannot return null for a non-null field')
    return null
  }
  if (type.list) return value.map((v) => project(types, type.list, v, fields))
  if (!fields) return value
  const def = types[type.name].fields
  return Object.fromEntries(fields.map((f) => [f.alias, project(types, def[f.name].type, value[f.name], f.fields)]))
}

/**
 * The fake service. `fault` (settable) is consulted per request and per root field:
 *   fault.http = { status, retryAfter }          the whole request fails
 *   fault.field = (field, args) => errorType     that root field fails
 *   fault.reply = object                         answered with 200 instead of running anything
 *   fault.drop  = true                           the request is carried out, then the connection cut
 */
export async function createFakeAppSync({ apiKey = 'test-api-key', templateText, pageCap, omitConflictItem } = {}) {
  const template = readTemplate(templateText)
  const resolvers = await loadResolvers(template)
  const types = parseSchema(template.schema)
  const store = createStore(template)
  const service = { template, resolvers, types, store, apiKey, fault: {}, requests: [], options: { pageCap, omitConflictItem } }

  service.execute = ({ query, variables = {} }) => {
    let doc
    let root
    try {
      doc = parseDocument(query)
      root = doc.operation === 'query' ? 'Query' : 'Mutation'
      for (const v of Object.keys(variables)) if (!doc.variables[`$${v}`]) throw new Error(`undeclared variable ${v}`)
      for (const [name, declared] of Object.entries(doc.variables)) {
        const required = declared.endsWith('!')
        coerce(types, { required, name: declared.replace('!', '') }, variables[name.slice(1)], name)
      }
      for (const f of doc.fields) {
        const def = types[root].fields[f.name]
        if (!def) throw new Error(`Field '${f.name}' in type '${root}' is undefined`)
        for (const [a, v] of Object.entries(f.args)) {
          if (!def.args[a]) throw new Error(`Unknown argument ${a}`)
          if (v.startsWith('$') && !doc.variables[v]) throw new Error(`undeclared variable ${v}`)
          const declared = doc.variables[v]
          if (declared && declared.replace('!', '') !== def.args[a].name) throw new Error(`${v} has the wrong type for ${a}`)
          if (declared && def.args[a].required && !declared.endsWith('!')) throw new Error(`${v} must be non-null for ${a}`)
        }
        for (const [a, t] of Object.entries(def.args)) if (t.required && !(a in f.args)) throw new Error(`Missing argument ${a}`)
        checkSelection(types, def.type, f.fields)
      }
    } catch (e) {
      return { data: null, errors: [{ message: `Validation error: ${e.message}` }] }
    }
    const data = {}
    const errors = []
    let nulled = false
    for (const f of doc.fields) {
      const def = types[root].fields[f.name]
      const args = Object.fromEntries(
        Object.entries(f.args).map(([a, v]) => [a, v.startsWith('$') ? (variables[v.slice(1)] ?? null) : JSON.parse(v)]),
      )
      try {
        const injected = service.fault.field?.(f.name, args)
        if (injected) throw new ResolverError(`injected ${injected}`, injected)
        const value = runResolver(resolvers[`${root}.${f.name}`], template, store, structuredClone(args), service.options)
        data[f.alias] = project(types, def.type, value, f.fields)
      } catch (e) {
        data[f.alias] = null
        nulled ||= def.type.required
        errors.push({ path: [f.alias], errorType: e.type ?? 'MappingTemplate', message: e.message })
      }
    }
    return { data: nulled ? null : data, ...(errors.length ? { errors } : {}) }
  }

  const server = http.createServer((req, res) => {
    let body = ''
    req.on('data', (d) => (body += d))
    req.on('end', () => {
      const send = (status, json, headers = {}) => res.writeHead(status, { 'content-type': 'application/json', ...headers }).end(JSON.stringify(json))
      let sent
      try {
        sent = JSON.parse(body)
      } catch {
        return send(400, { errors: [{ errorType: 'MalformedHttpRequestException', message: 'bad body' }] })
      }
      service.requests.push({ method: req.method, path: req.url, headers: req.headers, ...sent })
      const http_ = service.fault.http
      if (http_) {
        return send(http_.status, { errors: [{ errorType: 'Injected', message: 'injected' }] }, http_.retryAfter ? { 'retry-after': String(http_.retryAfter) } : {})
      }
      if (req.headers['x-api-key'] !== service.apiKey) {
        return send(401, { errors: [{ errorType: 'UnauthorizedException', message: 'You are not authorized to make this call.' }] })
      }
      if (req.method !== 'POST' || req.url !== '/graphql') return send(404, { errors: [{ message: 'not found' }] })
      if (service.fault.reply) return send(200, service.fault.reply)
      const out = service.execute(sent)
      if (service.fault.drop) return req.socket.destroy()
      send(200, out)
    })
  })
  service.listen = async (port = 0) => {
    await new Promise((resolve) => server.listen(port, '127.0.0.1', resolve))
    service.url = `http://localhost:${server.address().port}/graphql`
    return service.url
  }
  service.close = () => {
    server.closeAllConnections()
    server.close()
  }
  return service
}
