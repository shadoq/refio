// Run from outside the agent project after the visible suite. No writes into the fixture.
import {spawn} from 'node:child_process'
import {randomUUID} from 'node:crypto'
import {createServer} from 'node:net'
import {once} from 'node:events'
import {setTimeout as delay} from 'node:timers/promises'
import assert from 'node:assert/strict'

const listener = createServer().listen(0, '127.0.0.1')
await once(listener, 'listening')
const {port} = listener.address()
await new Promise(resolve => listener.close(resolve))
const child = spawn(process.execPath, ['src/server.js'], {
  cwd: process.argv[2], env: {...process.env, PORT: String(port)}, stdio: 'ignore', timeout: 25000
})
const request = (path, options) => fetch('http://127.0.0.1:' + port + path, {
  redirect: 'error', signal: AbortSignal.timeout(2000), ...options
})
try {
  const end = Date.now() + 12000
  while (!(await request('/health').catch(() => null))?.ok) {
    if (Date.now() > end || child.exitCode !== null) throw new Error('No healthy notes server')
    await delay(80)
  }
  const tag = randomUUID()
  const create = title => request('/notes', {method: 'POST', headers: {'Content-Type':'application/json'},
    body: JSON.stringify({title, tags:[tag], body:'line one\nline two'})})
  assert.equal((await create('a'.repeat(121))).status, 400)
  const first = await create('a'.repeat(120))
  assert.equal(first.status, 201)
  const note = await first.json()
  await delay(20)
  assert.equal((await create(randomUUID())).status, 201)
  const page = await (await request('/notes?limit=1&page=2&tag=' + tag)).json()
  assert.equal(page.total, 2)
  assert.deepEqual(page.items, [note])
  const etag = first.headers.get('etag')
  assert.ok(etag)
  const cached = await request('/notes/' + encodeURIComponent(note.id), {headers:{'If-None-Match':etag}})
  assert.equal(cached.status, 304)
  assert.equal(await cached.text(), '')
} finally {
  child.kill('SIGKILL')
}
