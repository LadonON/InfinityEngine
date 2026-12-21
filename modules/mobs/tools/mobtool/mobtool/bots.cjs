'use strict'
const fs = require('node:fs')
const { monitorEventLoopDelay } = require('node:perf_hooks')

function tactics(distance, time, id, dodge, wave, grounded) {
  const side = (Math.floor(time / 1300) + id) % 2 === 0
  return { forward: distance > 2.15 && !dodge, back: dodge || distance < 1.4,
    left: side, right: !side, jump: grounded && wave, sprint: distance > 4 }
}
module.exports = { tactics }

if (require.main === module) {
  const mineflayer = require('mineflayer')
  const { patchClient } = require('mcflow-server/dist/bots.js')
  const config = JSON.parse(process.argv[2])
  const lag = monitorEventLoopDelay({ resolution: 10 })
  lag.enable()
  const active = new Map()
  let shuttingDown = false
  let cueOffset = 0
  let waveUntil = 0
  let dodgeUntil = 0
  function log(bot, event, fields = {}) {
    process.stdout.write(JSON.stringify({ time: Date.now() / 1000, bot, event, ...fields }) + '\n')
  }

  function join(id) {
    if (shuttingDown) return
    const username = config.gateNames ? config.gateNames[id - 1] : 'IeTest' + String(id).padStart(3, '0')
    if (!/^(IeTest\d{3}|Perf\d+|Mem\d+)$/.test(username)) throw Error('Unknown test bot')
    const bot = mineflayer.createBot({ username, host: '127.0.0.1', port: config.port,
      auth: 'offline', version: '26.1', viewDistance: 'tiny', hideErrors: true })
    patchClient(bot._client)
    // Mineflayer immediately echoes every correction at distant spawns. Keep teleport
    // acknowledgements, but send at most one movement update per 50 ms client tick.
    const send = bot._client.write.bind(bot._client)
    let lastMove = -Infinity
    bot._client.write = (packet, fields) => {
      if (['position', 'position_look', 'look', 'flying'].includes(packet)) {
        const now = performance.now()
        if (now - lastMove < 45) return
        lastMove = now
      }
      return send(packet, fields)
    }
    const state = { bot, packets: 0, ready: false }
    active.set(username, state)
    const emit = (event, fields) => log(username, event, fields)
    bot._client.on('packet', () => state.packets++)
    bot.once('spawn', () => { state.ready = true; emit('spawn') })
    bot.on('death', () => emit('death'))
    bot.on('error', err => emit('error', { message: err.message }))
    bot.on('kicked', reason => emit('kicked', { reason: JSON.stringify(reason).slice(0, 240) }))
    bot.once('end', () => { active.delete(username); emit('quit') })
    if (config.mode === 'probe') {
      bot._client.on('world_particles', packet => emit('particles', { count: packet.particles ?? packet.count }))
      bot.on('physicsTick', () => {
        if (bot.heldItem?.name === 'shield' && !bot.usingHeldItem) bot.activateItem()
      })
    }
    if (config.mode !== 'combat') return

    let nextStrike = 0
    let nextMove = 0
    let evade = 0
    let dodging = false
    const inside = pos => Math.hypot(...config.center.map((n, i) => n - [pos.x, pos.y, pos.z][i])) <= config.radius
    const enemy = e => e.name === config.target && inside(e.position)
    bot.on('entityHurt', e => {
      if (e === bot.entity) emit('hurt', { health: bot.health })
    })
    bot.on('entitySwingArm', e => { if (enemy(e)) evade = Date.now() + 420 })
    bot.on('physicsTick', () => {
      const now = Date.now()
      if (now < nextMove || !state.ready || !bot.entity || bot.health <= 0) return
      nextMove = now + 90
      const me = bot.entity.position
      const target = inside(me) && bot.nearestEntity(enemy)
      if (!target) { bot.clearControlStates(); return }
      const distance = me.distanceTo(target.position)
      const missile = bot.nearestEntity(e => ['arrow', 'fireball', 'trident'].includes(e.name) &&
        me.distanceTo(e.position) < 6 && e.velocity.dot(me.minus(e.position)) > 0)
      if (missile) evade = now + 340
      const dodge = now < Math.max(evade, dodgeUntil)
      const keys = tactics(distance, now, id, dodge, now < waveUntil, bot.entity.onGround)
      bot.lookAt(target.position.offset(0, 1, 0), true).catch(err => emit('error', { message: err.message }))
      for (const [key, value] of Object.entries(keys)) bot.setControlState(key, value)
      if (dodge && !dodging) emit('dodge')
      dodging = dodge
      if (keys.jump) emit('jump')
      if (!dodge && distance < 2.95 && now >= nextStrike) {
        nextStrike = now + 650
        bot.attack(target)
        emit('strike', { target: target.id, distance })
      }
    })
  }
  if (config.mode === 'combat') setInterval(() => {
    if (!fs.existsSync(config.cues)) return
    const text = fs.readFileSync(config.cues, 'utf8')
    if (cueOffset > text.length) cueOffset = 0
    const end = text.lastIndexOf('\n') + 1
    for (const line of text.slice(cueOffset, end).trim().split('\n')) {
      if (!line) continue
      const cue = JSON.parse(line)
      if (cue.event === 'wave') waveUntil = cue.time * 1000 + 320
      if (cue.event === 'telegraph') dodgeUntil = cue.time * 1000 + 500
    }
    cueOffset = end
  }, 80)
  setInterval(() => {
    const packets = {}
    for (const [name, state] of active) {
      if (state.ready) packets[name] = state.packets
    }
    log(null, 'sample', { worker: config.start, packets, lag_ms: lag.percentile(99) / 1e6 })
    lag.reset()
  }, 1000)
  for (let i = 0; i < config.count; i++) {
    const id = config.start + i
    setTimeout(() => join(id), (id - 1) * 450)
  }
  process.stdin.resume()
  process.stdin.on('end', () => {
    shuttingDown = true
    for (const { bot } of active.values()) bot.quit()
    setTimeout(() => process.exit(0), 500)
  })
}
