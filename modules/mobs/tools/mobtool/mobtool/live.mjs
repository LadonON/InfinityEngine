// Use the pinned mcflow modules. A second MCP server would stop the shared Paper process on stdin close.
import { createInterface } from 'node:readline'
import { pathToFileURL } from 'node:url'
import { join, dirname } from 'node:path'
import { mkdirSync } from 'node:fs'
import { createHash } from 'node:crypto'
const load = name => import(pathToFileURL(join(process.argv[2], 'dist', name + '.js')).href)
const { loadWorkspace, loadLocal } = await load('workspace')
const { ServerController } = await load('serverProcess')
const { runCommand } = await load('rcon')
const { attach, loadClientState, waitFor, screenshotPath } = await load('client')
const ws = loadWorkspace()
const local = loadLocal(ws)
const server = new ServerController(ws, () => local)
const { PackServer } = await load('packServer')
const packs = new PackServer(join(ws.stateDir, 'packs'), local.packPort)

async function run(name, a) {
  if (name === 'server_command') return runCommand(local.rconPort, local.rconPassword, a.cmd)
  if (name === 'server_status') return server.status()
  if (name === 'server_restart') return server.restart()
  if (name === 'server_stop') return server.stop()
  if (name === 'gate_resource_pack') {
    const { validate, expectedPackFormat } = await load('pack')
    const { checkPack } = await load('packcheck')
    const dir = join(ws.root, 'resourcepacks', 'mobs')
    const { issues, packFormat } = validate(dir)
    issues.push(...checkPack(dir).issues)
    if (packFormat !== expectedPackFormat(ws)) issues.push('wrong pack format')
    return { pass: !issues.length, issues }
  }
  if (name === 'serve_pack') {
    const built = (await load('pack')).buildPack(ws, 'mobs')
    const url = packs.url(built.name, built.sha1)
    try { await packs.ensureRunning() } catch (e) {
      if (e.code !== 'EADDRINUSE') throw e
    }
    const response = await fetch(url, {redirect:'error', signal:AbortSignal.timeout(15000)})
    if (createHash('sha1').update(Buffer.from(await response.arrayBuffer())).digest('hex') !== built.sha1)
      throw Error('The local pack server did not return the new pack')
    const { updateProperties } = await load('properties')
    updateProperties(join(ws.serverDir, 'server.properties'), {
      'resource-pack': url, 'resource-pack-sha1': built.sha1, 'require-resource-pack': 'true'
    })
    return built.sha1
  }
  const bridge = await attach(loadClientState(ws), 2000)
  try {
    if (name === 'client_join') {
      await bridge.call('window_size', {width:1280, height:720})
      await bridge.call('connect', {address:'127.0.0.1:' + local.serverPort})
      return await waitFor(bridge, s => s.inWorld && (!s.screen || s.screen === 'PauseScreen'), 120000, 'join')
    }
    if (name === 'client_screenshot') {
      const path = screenshotPath(ws, a.task, a.label)
      mkdirSync(dirname(path), {recursive:true})
      await bridge.call('screenshot', {path})
      return path
    }
    throw Error('Unsupported tool ' + name)
  } finally { bridge.close() }
}

for await (const line of createInterface({input:process.stdin})) {
  try {
    console.log(JSON.stringify({value:await run(...JSON.parse(line))}))
  } catch (e) {
    console.log(JSON.stringify({error:e.message}))
  }
}
packs.close()
if (server.child?.exitCode === null) await server.stop()
