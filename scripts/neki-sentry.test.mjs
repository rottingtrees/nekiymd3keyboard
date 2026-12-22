import test from 'node:test'
import assert from 'node:assert/strict'
import { destination, events, send } from './neki-sentry.mjs'

const dsn = 'https://abcdef@demo.invalid/123'
const report = { id: 'a'.repeat(32), version: '1.8.2', sdk: 35, debug: false,
  time: Date.now(), type: 'java.lang.Exception', message: 'private',
  frames: [{ module: 'dev.neki.Keyboard', function: 'run', lineno: 42, vars: 'private' }] }
const batch = reports => events({ format: 'neki-1', reports })

test('only whitelisted fields reach the envelope', async () => {
  let count = 0
  await send(batch([report]), dsn, async (url, options) => {
    count++
    assert.equal(url, 'https://demo.invalid/api/123/envelope/?sentry_version=7&sentry_key=abcdef')
    assert.equal(options.redirect, 'error')
    assert.ok(!options.body.includes('private'))
    const [header, item, event] = options.body.trim().split('\n').map(x => JSON.parse(x))
    assert.equal(header.event_id, report.id)
    assert.equal(item.type, 'event')
    assert.equal(event.exception.values[0].stacktrace.frames[0].lineno, 42)
    return { ok: true, status: 200 }
  })
  assert.equal(count, 1)
})
test('reject invalid inputs and stop on HTTP errors', async () => {
  assert.throws(() => destination('http://key@demo.invalid/123'))
  assert.throws(() => batch([report, report]))
  assert.throws(() => batch([{ ...report, type: 'input text' }]))
  await assert.rejects(send(batch([report]), dsn, async () => ({ ok: false, status: 429 })), /429/)
})
