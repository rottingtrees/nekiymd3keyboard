#!/usr/bin/env node
// Node 18+. The export never determines the destination or supplies arbitrary Sentry fields.
import { readFileSync, statSync } from 'node:fs'
import { pathToFileURL } from 'node:url'

function requireValid(ok) {
  if (!ok) throw new Error('Неверный формат отчёта Neki')
}

function symbol(value) {
  requireValid(typeof value === 'string' && /^[a-zA-Z0-9_$.<>+-]{1,256}$/.test(value))
  return value
}

export function events(data) {
  requireValid(data?.format === 'neki-1' && Array.isArray(data.reports) &&
    data.reports.length > 0 && data.reports.length <= 50)
  const seen = new Set()
  return data.reports.map(r => {
    requireValid(typeof r.id === 'string' && /^[0-9a-f]{32}$/.test(r.id) && !seen.has(r.id))
    seen.add(r.id)
    requireValid(Number.isSafeInteger(r.time) && r.time > 0 && r.time <= Date.now() + 600000)
    requireValid(Number.isInteger(r.sdk) && r.sdk >= 26 && r.sdk < 1000 && typeof r.debug === 'boolean')
    requireValid(typeof r.version === 'string' && /^\d+(\.\d+){1,3}$/.test(r.version))
    requireValid(Array.isArray(r.frames) && r.frames.length <= 64)
    const frames = r.frames.map(f => {
      const frame = { module: symbol(f.module), function: symbol(f.function), in_app: f.module.startsWith('dev.neki.') }
      if (f.filename !== undefined) {
        requireValid(typeof f.filename === 'string' && /^[a-zA-Z0-9_$.+-]{1,150}\.(kt|java)$/.test(f.filename))
        frame.filename = f.filename
      }
      if (f.lineno !== undefined) {
        requireValid(Number.isSafeInteger(f.lineno) && f.lineno > 0)
        frame.lineno = f.lineno
      }
      return frame
    })
    return {
      event_id: r.id, timestamp: r.time / 1000, platform: 'java', level: 'fatal',
      release: 'dev.neki@' + r.version, environment: r.debug ? 'debug' : 'release',
      tags: { android_api: String(r.sdk) },
      exception: { values: [{ type: symbol(r.type), mechanism: { type: 'generic', handled: false },
        ...(frames.length ? { stacktrace: { frames } } : {}) }] }
    }
  })
}

export function destination(dsn) {
  const url = new URL(dsn)
  const project = url.pathname.split('/').pop()
  if (url.protocol !== 'https:' || !/^[a-z0-9]+$/i.test(url.username) ||
      url.password || !/^\d+$/.test(project) || url.search || url.hash)
    throw new Error('Нужен публичный HTTPS DSN проекта Sentry')
  return url.origin + url.pathname.slice(0, -project.length) + 'api/' + project +
    '/envelope/?sentry_version=7&sentry_key=' + url.username
}

export async function send(batch, dsn, post = fetch) {
  const endpoint = destination(dsn)
  for (const event of batch) {
    const body = [JSON.stringify({ event_id: event.event_id }), '{"type":"event"}',
      JSON.stringify(event), ''].join('\n')
    const response = await post(endpoint, { method: 'POST', redirect: 'error',
      headers: { 'Content-Type': 'application/x-sentry-envelope' }, body,
      signal: AbortSignal.timeout(20000) })
    if (!response.ok) throw new Error('HTTP ' + response.status + ' для ' + event.event_id)
    console.log('Sentry HTTP ' + response.status + ' — ' + event.event_id)
  }
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  try {
    const [path, flag, ...rest] = process.argv.slice(2)
    if (!path || rest.length || (flag !== undefined && flag !== '--send'))
      throw new Error('node neki-sentry.mjs report.json [--send]')
    requireValid(statSync(path).size <= 8 * 1024 * 1024)
    const batch = events(JSON.parse(readFileSync(path, 'utf8')))
    if (!flag) console.log(JSON.stringify(batch, null, 2))
    else {
      if (!process.env.SENTRY_DSN) throw new Error('Задайте SENTRY_DSN')
      await send(batch, process.env.SENTRY_DSN)
    }
  } catch (err) {
    console.error(err instanceof SyntaxError ? 'Ошибка JSON' : err.message)
    process.exitCode = 1
  }
}
