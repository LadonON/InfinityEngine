// Aims a bot at each body part and at the air beside it, attacks what a player's crosshair would pick within 3 blocks,
// and reads the mob's health from the server. usage: node hit_parts.mjs <instance id> [posed <attack> <seconds>]
import { createRequire } from 'node:module'
import { execFileSync } from 'node:child_process'
import { fileURLToPath } from 'node:url'
const require = createRequire('C:/Users/Landon/AppData/Local/npm-cache/_npx/5aecde46feca0977/node_modules/x.js')
const mineflayer = require('mineflayer')
const { Vec3 } = require('vec3')
const { patchClient } = await import('file:///C:/Users/Landon/AppData/Local/npm-cache/_npx/5aecde46feca0977/node_modules/mcflow-server/dist/bots.js')
const iid = process.argv[2]
const py = fileURLToPath(new URL('./rcon.py', import.meta.url))
const rcon = (...c) => execFileSync('python', [py, ...c], { encoding: 'utf8' })
const json = (c) => JSON.parse(rcon(c).split('\n').find(l => l.startsWith('IE ')).slice(3))
const sleep = ms => new Promise(r => setTimeout(r, ms))
const still = process.argv[3] === 'posed'   // the idle air points only fit the rest pose
const NAME = 'HitBot', REACH = 3
const bot = mineflayer.createBot({ host: '127.0.0.1', port: 25565, username: NAME, auth: 'offline', hideErrors: true, version: process.env.BOT_VERSION || '26.1' })
patchClient(bot._client)
bot.on('error', e => console.log('error', e.message)); bot.on('kicked', r => console.log('kicked', r))
bot.on('resourcePack', () => bot.acceptResourcePack())
await new Promise(r => bot.once('spawn', r))
await sleep(1500)
rcon(`gamemode survival ${NAME}`, `attribute ${NAME} minecraft:gravity base set 0`, `effect give ${NAME} minecraft:resistance infinite 4 true`, `clear ${NAME}`, `item replace entity ${NAME} weapon.mainhand with minecraft:wooden_hoe`)
bot.physicsEnabled = false
function box(e) {
  if (e.name === 'interaction') { const w = e.metadata?.[8], h = e.metadata?.[9]; return w > 0 && h > 0 ? [w, h] : null }
  return null
}
function pick(eye, dir) {
  let best = null
  for (const e of Object.values(bot.entities)) {
    const b = box(e); if (!b) continue
    const p = (e.vehicle || e).position, lo = [p.x - b[0] / 2, p.y, p.z - b[0] / 2], hi = [p.x + b[0] / 2, p.y + b[1], p.z + b[0] / 2]
    const o = [eye.x, eye.y, eye.z], d = [dir.x, dir.y, dir.z]
    let t0 = 0, t1 = REACH
    for (let i = 0; i < 3; i++) {
      if (Math.abs(d[i]) < 1e-9) { if (o[i] < lo[i] || o[i] > hi[i]) t1 = -1; continue }
      const a = (lo[i] - o[i]) / d[i], c = (hi[i] - o[i]) / d[i]
      t0 = Math.max(t0, Math.min(a, c)); t1 = Math.min(t1, Math.max(a, c))
    }
    if (t0 <= t1 && (!best || t0 < best.t)) best = { t: t0, e }
  }
  return best
}
const health = () => json('ie list live').items.find(i => i.id === iid).health
async function swing(label, target, from, part) {
  const eye = target.plus(from)
  rcon(`tp ${NAME} ${eye.x.toFixed(3)} ${(eye.y - 1.62).toFixed(3)} ${eye.z.toFixed(3)}`)
  await sleep(900)
  let want = null
  if (part) {       // aim at where this part's box is now: the one nearest to where it was, of the same height
    const near = Object.values(bot.entities).filter(e => box(e) && Math.abs(box(e)[1] - part[4]) < 0.02)
      .sort((m, n) => (m.vehicle || m).position.offset(0, box(m)[1] / 2, 0).distanceTo(target) - (n.vehicle || n).position.offset(0, box(n)[1] / 2, 0).distanceTo(target))
    want = near[0]; target = (want.vehicle || want).position.offset(0, box(want)[1] / 2, 0)
  }
  const dir = target.minus(eye).normalize()
  const before = health(), hit = pick(eye, dir)
  if (hit) { await bot.lookAt(target, true); bot.attack(hit.e) }
  await sleep(450)
  const after = health()
  const what = !hit ? 'nothing to hit' : want && hit.e !== want ? `another part in front, at ${hit.t.toFixed(2)}` : `its box, at ${hit.t.toFixed(2)}`
  console.log(`${label.padEnd(30)} ${what.padEnd(34)} ${before} -> ${after}`)
}
const parts = json(`ie debug ${iid} hitbox`).parts
const F = { front: new Vec3(0, 0, -2), back: new Vec3(0, 0, 2), east: new Vec3(2, 0, 0), west: new Vec3(-2, 0, 0) }
const SIDE = { panel_back: 'back', panel_right: 'east', panel_left: 'west', robe_three: 'back', drape_right: 'east', upper_right: 'back', upper_left: 'back', fore_left: 'west', drape_left: 'west', fore_right: 'east' }
const hold = async () => { if (still) { const r = json(`ie pose ${iid} ${process.argv[4]} ${process.argv[5]} ${NAME}`); if (!r.ok) throw new Error(r.error); await sleep(process.argv[5] * 1000 + 700) } }
for (const name of Object.keys(parts)) {
  await hold()
  const p = json(`ie debug ${iid} hitbox`).parts[name]
  await swing(name, new Vec3(p[0], p[1] + p[4] / 2, p[2]), F[SIDE[name.replace('box_', '')] || 'front'], p)
}
// Air: each point is clear of the drawn body.
const air = { 'above the hood': [5000, 154.75, 5000], 'between staff and robe': [5000.95, 150.9, 4999.3], 'between left hand and robe': [4999.15, 150.7, 4999.6], 'right of the staff': [5001.75, 151, 4999.4], 'left of the left hand': [4998.2, 152, 4999.3], 'under the left sleeve': [4998.9, 150.6, 4999.7], 'above the left shoulder': [4998.9, 153.4, 5000], 'in front of the robe': [5000.9, 150.2, 4998.9] }
if (!still) for (const [k, v] of Object.entries(air)) await swing('air: ' + k, new Vec3(...v), F.front)
bot.quit(); process.exit()
