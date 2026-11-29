if (typeof ServerGame !== 'undefined') {
  startGame()
}

function startGame() {
  const timer = require('kasuga:timer').default
  const { build } = require('./layout')
  const { shaft } = require('./shaft')
  const { lift } = require('./lift')
  const { prism } = require('./prism')
  const { presentation } = require('./presentation')
  const dimension = 'portal_chambers:facility'
  const trigger = { start: 'portal_start', shaft: 'portal_shaft', retry: 'portal_retry', exit: 'portal_exit' }
  const shaftRoom = 4
  const prismRoom = 5
  const smallBounds = '0 0 28 109'
  const device = 'carrot_on_a_stick'
  const deviceName = 'Aperture Portal Device'
  const buttons = [[7, 66, 4], [7, 66, 12], [7, 66, 21]]
  const watch = buttons.slice()
  for (let z = 0; z <= 96; z += 16) {
    watch.push([0, 65, z], [16, 65, z])
  }
  const shaftWatch = watch.length
  watch.push(...shaft.watch)
  const prismWatch = watch.length
  watch.push(...prism.watch)

  function panel(position, yaw, face, target) {
    return { position, yaw, face, target }
  }

  const panels = {
    hub: panel([1.5, 65, 13.5], -90, [1, 0]),
    cube: panel([21.5, 65, 4.5], 90, [-1, 0]),
    button: panel([21.5, 65, 12.5], 90, [-1, 0]),
    exit: panel([21.5, 65, 21.5], 90, [-1, 0]),
    lower: panel([1.5, 65, 39.5], -90, [1, 0], [0, 65, 39]),
    upper: panel([11.5, 69, 40.5], 0, [0, 1]),
    ceiling: panel([23.5, 73, 45.5], 90, [-1, 0], [24, 73, 45]),
    furnaceStart: panel([1.5, 65, 70.5], -90, [1, 0], [0, 65, 70]),
    furnaceMiddle: panel([27.5, 65, 85.5], 90, [-1, 0], [28, 65, 85]),
    furnaceExit: panel([1.5, 65, 101.5], -90, [1, 0], [0, 65, 101]),
    ...shaft.panels,
    ...prism.panels,
  }
  const rooms = [null,
    { name: '01  PORTAL CAROUSEL', spawn: [4.5, 65, 12.5], yaw: -90, hint: 'Set the blue portal using the three consoles. Right-click the cube to pick it up and the plate to place it.' },
    { name: '02  PORTAL GUN', spawn: [5.5, 65, 39.5], yaw: 90, hint: 'Hold the device and right-click the white panel. The orange portal is fixed.' },
    { name: '03  INCINERATOR', spawn: [6.5, 65, 70.5], yaw: -90, hint: 'Right-click places blue. Sneak and right-click places orange. Link the platforms across the furnace.' },
    shaft.room, prism.room,
  ]
  const colors = { blue: '0.10,0.62,1.0', orange: '1.0,0.42,0.06' }
  const routeNames = ['cube', 'button', 'exit']
  const cubeBlock = [18, 65, 4]
  const buttonBlock = [18, 65, 12]
  const dropped = '@e[type=item,nbt={Item:{components:{"minecraft:custom_data":{portal_chambers:1b}}}}]'
  const request = { dimension, stateKey: 'portal_chambers:session', watch, triggers: Object.values(trigger),
    useItem: device, itemKey: 'portal_chambers', rayDistance: 96, deviceUseEvents: true, rigidBlocks: true, preventFallDamage: true }
  let loggedError

  function tell(operations, player, text, color = 'gray') {
    operations.push(['tellraw', player.name + ' ' + JSON.stringify({ text, color })])
  }

  function title(operations, player, text, color, type = 'title') {
    operations.push(['title', player.name + ' ' + type + ' ' + JSON.stringify({ text, color, bold: true })])
  }

  function sound(operations, player, id, volume = 0.55, pitch = 1.2) {
    const soundId = id.includes(':') ? id : 'minecraft:' + id
    operations.push(['playsound', soundId + ' master ' + player.name + ' ' + player.position.join(' ') + ' ' + volume + ' ' + pitch])
  }

  function teleport(operations, player, position, yaw, world = dimension, pitch = 0) {
    operations.push(['teleport', player.uuid, world, position, yaw, pitch])
  }

  function clear(operations, player) {
    operations.push(['removeDevice', player.uuid], ['kill', dropped])
  }

  function enter(game, operations, player, index) {
    const room = rooms[index]
    Object.assign(game, { room: index, stage: 0, cooldown: 0, cube: 0, clickTick: player.clickTick,
      blue: index === 1 ? 'cube' : null,
      orange: index === 1 ? 'hub' : index === 2 ? 'upper' : null, pumps: 0, pressed: [], open: false })
    operations.push(['gamemode', 'adventure ' + player.name])
    if (index === 1) {
      clear(operations, player)
      operations.push(['setblock', '18 65 4 iron_block'], ['setblock', '18 65 12 heavy_weighted_pressure_plate'],
        ['fill', '16 65 21 16 67 22 orange_concrete'], ['fill', '16 68 21 16 68 22 ochre_froglight'])
    } else operations.push(['grantDevice', player.uuid, deviceName])
    if (index === shaftRoom) {
      lift.clear(operations)
      delete game.lift
      shaft.gate(operations, false)
      shaft.resetCube(operations)
      shaft.pumpIndicators(operations, 0)
    }
    if (index === prismRoom) {
      prism.gate(operations, false)
      prism.resetCube(operations)
    }
    teleport(operations, player, room.spawn, room.yaw, dimension, room.pitch || 0)
    title(operations, player, room.name, index === 3 ? 'gold' : 'aqua')
    tell(operations, player, room.hint)
  }

  function exit(game, operations, player, completed) {
    clear(operations, player)
    removeCourse(game, operations)
    const origin = game.origin
    teleport(operations, player, origin.position, origin.yaw, origin.dimension, origin.pitch)
    operations.push(['gamemode', origin.mode + ' ' + player.name])
    if (completed) {
      title(operations, player, 'TESTING COMPLETE', 'aqua')
      tell(operations, player, game.room === prismRoom ? 'Prism Array cleared. /trigger portal_shaft plays again.' :
        'You cleared all three chambers. /trigger portal_start plays again.', 'aqua')
    }
    return {}
  }

  function removeCourse(game, operations) {
    const large = game.room >= shaftRoom || game.loading === shaftRoom
    operations.push(['kill', large ? shaft.sceneSelector : '@e[tag=pc.scene]'],
      ['forceload', 'remove ' + (large ? shaft.bounds : smallBounds)])
    if (large) {
      lift.clear(operations)
      operations.push(['rigidRemove', shaft.cube.id], ['rigidRemove', prism.cube.id],
        ['kill', '@e[tag=prism.scene]'], ['forceload', 'remove ' + prism.bounds])
    }
  }

  function sameBlock(first, second) {
    return first && second && first.every((coordinate, axis) => coordinate === second[axis])
  }

  function inRange(value, start, end) {
    return value >= start && value <= end
  }

  function carousel(game, operations, player, powered) {
    const button = powered.slice(0, 3).findIndex((on, index) => on && !game.pressed?.[index])
    game.pressed = powered.slice(0, 3)
    if (button >= 0) {
      game.blue = routeNames[button]
      title(operations, player, 'BLUE PORTAL / ' + game.blue.toUpperCase(), 'aqua', 'actionbar')
    }
    if (player.click && player.clickTick !== game.clickTick) {
      game.clickTick = player.clickTick
      if (game.cube === 0 && sameBlock(player.click, cubeBlock)) {
        game.cube = 1
        operations.push(['setblock', '18 65 4 air'])
        title(operations, player, 'CUBE IN HAND / RIGHT-CLICK THE PLATE', 'aqua', 'actionbar')
      } else if (game.cube === 1 && sameBlock(player.click, buttonBlock)) {
        game.cube = 2
        operations.push(['setblock', '18 65 12 iron_block'], ['fill', '16 65 21 16 67 22 air'], ['fill', '16 68 21 16 68 22 sea_lantern'])
        sound(operations, player, 'block.iron_door.open')
        title(operations, player, 'CUBE DOCKED / EXIT UNLOCKED', 'green', 'actionbar')
      }
    }
    const [x, y, z] = player.position
    if (game.cube === 2 && inRange(x, 13, 15.8) && inRange(y, 65, 67) && inRange(z, 21, 23)) {
      enter(game, operations, player, 2)
      return true
    }
    return false
  }

  function aimedPanel(game, player) {
    if (game.room === shaftRoom) return shaft.aimedPanel(player)
    if (game.room === prismRoom) return shaft.aimedPanel(player, prism.panels)
    const allowed = game.room === 2
      ? (game.stage ? ['lower', 'ceiling'] : ['lower'])
      : (game.stage ? ['furnaceStart', 'furnaceMiddle', 'furnaceExit'] : ['furnaceStart', 'furnaceMiddle'])
    return allowed.find(name => {
      const [x, y, z] = panels[name].target
      return player.hit && player.hit[0] === x && player.hit[2] === z && inRange(player.hit[1], y, y + 1)
    })
  }

  function shoot(game, operations, player, use, prop) {
    const shot = { ...use, name: player.name }
    const cubeId = game.room === prismRoom ? prism.cube.id : shaft.cube.id
    if (game.room >= shaftRoom && !shot.sneaking && (shot.hitRigidBlock === cubeId || prop?.holder === player.uuid)) {
      operations.push(['rigidGrab', cubeId, player.uuid, shot.eye, shot.look])
      sound(operations, shot, 'block.chain.place', 0.7, 1.5)
      return
    }
    const color = game.room >= 3 && shot.sneaking ? 'orange' : 'blue'
    const target = aimedPanel(game, shot)
    shotEffects(operations, shot, color, target)
    if (!target) return
    const other = color === 'blue' ? 'orange' : 'blue'
    if (game[other] === target) game[other] = null
    game[color] = target
  }

  function shotEffects(operations, player, color, target) {
    const orange = color === 'orange'
    const [vx, vy, vz] = player.look
    const start = [player.eye[0] + vx * 0.98 - vz * 0.26, player.eye[1] + vy * 0.98 - 0.23,
      player.eye[2] + vz * 0.98 + vx * 0.26]
    const end = player.hitPosition || player.eye.map((value, axis) => value + player.look[axis] * request.rayDistance)
    const count = Math.min(42, Math.max(5, Math.ceil(Math.hypot(...end.map((value, axis) => value - start[axis])) * 2.1)))
    function dust(position, scale, spread, amount) {
      operations.push(['particle', 'dust{color:[' + colors[color] + '],scale:' + scale + '} ' +
        position.join(' ') + ' ' + spread.join(' ') + ' 0 ' + amount + ' force ' + player.name])
    }
    for (let point = 0; point < count; point++) {
      const position = start.map((value, axis) => value + (end[axis] - value) * point / count)
      dust(position, point < 4 ? 1.2 : 0.75, [0.012, 0.012, 0.012], 1)
    }
    dust(start, 0.9, [0.07, 0.06, 0.07], 7)
    sound(operations, player, 'kasuga_lib:energy_pulse', 0.82, orange ? 0.85 : 1.15)
    if (target) {
      const [nx, nz] = panels[target].face
      dust([end[0] + nx * 0.1, end[1], end[2] + nz * 0.1], 1.6, [0.14, 0.32, 0.14], 24)
      sound(operations, player, 'kasuga_lib:energy_latch', 0.65, orange ? 0.92 : 1.14)
    } else if (player.hitPosition) {
      const impact = end.map((value, axis) => value - player.look[axis] * 0.15)
      dust(impact, 0.7, [0.15, 0.15, 0.15], 9)
    }
  }

  function travel(game, operations, player) {
    if (game.cooldown > 0) game.cooldown--
    if (game.cooldown > 0 || !game.blue || !game.orange) return
    for (const [source, destination] of [[game.blue, game.orange], [game.orange, game.blue]]) {
      const [x, y, z] = player.position
      const [sx, sy, sz] = panels[source].position
      if (Math.hypot(x - sx, z - sz) > 0.8 || Math.abs(y - sy) > 0.55) continue
      const endpoint = panels[destination]
      const [dx, dy, dz] = endpoint.position
      const [fx, fz] = endpoint.face
      teleport(operations, player, [dx + 1.45 * fx, dy, dz + 1.45 * fz], endpoint.yaw)
      sound(operations, player, 'block.beacon.power_select', 0.7, 1.45)
      game.cooldown = 9
      if (game.room === shaftRoom) shaft.arrive(game, destination)
      if (!game.stage && (destination === 'upper' || destination === 'furnaceMiddle')) {
        game.stage = 1
        title(operations, player, destination === 'upper' ? 'AIM AT THE UPPER PANEL' : 'LINK THE FINAL PLATFORM', 'aqua', 'actionbar')
      }
      return
    }
  }

  function effects(game, operations, player) {
    for (const [color, id] of [['blue', game.blue], ['orange', game.orange]]) {
      if (!id) continue
      const [x, y, z] = panels[id].position
      if (Math.hypot(x - player.position[0], z - player.position[2]) > 35) continue
      const [fx, fz] = panels[id].face
      for (let index = 0; index < 18; index++) {
        const angle = index * Math.PI / 9
        const h = Math.cos(angle) * 0.49
        const v = Math.sin(angle) * 0.99
        const pos = [x - 0.43 * fx + h * fz, y + 1.02 + v, z - 0.43 * fz - h * fx]
        operations.push(['particle', 'dust{color:[' + colors[color] + '],scale:1.12} ' + pos.join(' ') + ' 0.03 0.04 0.03 0 2 normal ' + player.name])
      }
    }
  }

  function update(frame, operations) {
    let game = frame.state
    for (const player of frame.players) {
      const selected = player.signals[trigger.shaft] ? shaftRoom : player.signals[trigger.start] ? 1 : 0
      if (!selected || !player.alive) continue
      if (game.owner && game.owner !== player.uuid && frame.players.some(candidate => candidate.uuid === game.owner)) {
        tell(operations, player, 'A participant is already using the facility.', 'yellow')
        continue
      }
      if (!player.freeSlot && game.owner !== player.uuid) {
        tell(operations, player, 'Free one inventory slot for the portal device and try again.', 'yellow')
        continue
      }
      if (game.owner) removeCourse(game, operations)
      const { dimension: originDimension, mode, position, yaw, pitch } = player
      const origin = game.owner === player.uuid ? game.origin : { dimension: originDimension, mode, position, yaw, pitch }
      game = { owner: player.uuid, origin, room: 0, loading: selected }
      operations.push(['forceload', 'add ' + (selected === shaftRoom ? shaft.bounds : smallBounds)])
      if (selected === shaftRoom) operations.push(['forceload', 'add ' + prism.bounds])
      tell(operations, player, 'Aperture is preparing the test chambers.', 'aqua')
    }
    const player = frame.players.find(candidate => candidate.uuid === game.owner)
    if (!player || !player.alive) return game
    if (player.signals[trigger.exit]) return exit(game, operations, player, false)
    if (game.room === 0) {
      const large = game.loading === shaftRoom
      if (!frame.watched.slice(large ? shaftWatch : 0, large ? watch.length : shaftWatch).every(Boolean)) return game
      operations.push(['kill', large ? shaft.sceneSelector : '@e[tag=pc.scene]'], ...(large ? shaft.build : build))
      if (large) {
        operations.push(['kill', '@e[tag=prism.scene]'], ...lift.build, ...prism.build)
        game.expanded = true
      }
      enter(game, operations, player, large ? shaftRoom : 1)
      return game
    }
    if (player.signals[trigger.retry] || player.dimension !== dimension) {
      enter(game, operations, player, game.room)
      return game
    }

    if (game.room === shaftRoom && !game.expanded) {
      if (!frame.watched.slice(prismWatch).every(Boolean)) {
        operations.push(['forceload', 'add ' + prism.bounds])
        return game
      }
      operations.push(['kill', '@e[tag=prism.scene]'], ...lift.build, ...prism.build)
      game.expanded = true
    }
    if (game.lift) {
      if (lift.advance(game, operations, player, frame.tick)) {
        lift.clear(operations)
        delete game.lift
        operations.push(['rigidRemove', shaft.cube.id])
        enter(game, operations, player, prismRoom)
      }
      return game
    }

    const [x, y, z] = player.position
    if (game.room === 1 && carousel(game, operations, player, frame.powered)) return game
    const activeCube = frame.rigidBlocks[game.room === prismRoom ? prism.cube.id : shaft.cube.id]
    if (game.room >= 2) {
      operations.push(['kill', dropped])
      if (!player.hasDevice && player.freeSlot) operations.push(['grantDevice', player.uuid, deviceName])
      for (const use of player.deviceUses || []) shoot(game, operations, player, use, activeCube)
    }
    if (game.room === shaftRoom) {
      if (!activeCube && frame.rigidBodyAvailable) shaft.resetCube(operations)
      if (shaft.update(game, frame.powered.slice(shaftWatch), frame, player, operations, tell)) {
        game.blue = game.orange = null
        lift.start(game, operations, player, frame.tick)
        return game
      }
      if (y < (game.stage >= 3 ? 54 : 52)) {
        const point = game.stage >= 3 ? shaft.checkpoint : { position: shaft.room.spawn, yaw: shaft.room.yaw }
        if (game.stage < 3) {
          game.stage = 0
          game.blue = game.orange = null
        }
        teleport(operations, player, point.position, point.yaw)
        return game
      }
    }
    if (game.room === prismRoom) {
      if (!activeCube && frame.rigidBodyAvailable) prism.resetCube(operations)
      if (prism.update(game, activeCube, player, operations)) return exit(game, operations, player, true)
      if (y <= 86) {
        teleport(operations, player, prism.room.spawn, prism.room.yaw)
        return game
      }
    }
    if (game.room === 2) {
      if (inRange(x, 22, 23) && inRange(y, 73, 75) && inRange(z, 56, 57)) {
        enter(game, operations, player, 3)
        return game
      }
      if (x >= 9 && y < 67.9) {
        teleport(operations, player, game.stage ? [11.5, 69, 43.5] : rooms[2].spawn, game.stage ? -72 : 90)
        return game
      }
    }
    if (game.room === 3) {
      if (inRange(x, 12, 15) && inRange(y, 65, 68) && inRange(z, 107, 108)) return exit(game, operations, player, true)
      if (y < 63) {
        teleport(operations, player, game.stage ? [24.5, 65, 85.5] : rooms[3].spawn, game.stage ? 60 : -90)
        return game
      }
    }
    travel(game, operations, player)
    if (game.room < shaftRoom && frame.tick % 3 === 0) effects(game, operations, player)
    return game
  }

  timer.setInterval(() => {
    const previous = ServerGame.take()
    if (previous == null) {
      ServerGame.submit(JSON.stringify({ ...request, operations: [] }))
      return
    }
    const frame = JSON.parse(previous)
    const operations = []
    if (frame.error) {
      if (loggedError !== frame.error) console.error(frame.error)
      loggedError = frame.error
      ServerGame.submit(JSON.stringify({ ...request, operations }))
      return
    }
    const state = update(frame, operations)
    const owner = frame.players.find(player => player.uuid === state.owner)
    const next = state.room === prismRoom
    const scene = state.room >= shaftRoom && owner?.alive && owner.dimension === dimension
      ? presentation(state, owner, panels, aimedPanel(state, owner), next ? prism.lights : shaft.lights,
        frame.rigidBlocks[next ? prism.cube.id : shaft.cube.id], next ? prism.room : null) : null
    ServerGame.submit(JSON.stringify({ ...request, operations, state, scene }))
  }, 50)
  console.log('Portal Chambers ready. Use /trigger portal_shaft or /trigger portal_start.')
}
