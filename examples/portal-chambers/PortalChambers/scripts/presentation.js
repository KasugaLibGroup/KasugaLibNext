const blue = 0xff52ccff
const orange = 0xffffa043
const dim = 0xff70818a
const white = 0xffe4f2ef

function presentation(game, player, panels, target, lights, prop, room) {
  const scene = { player: player.uuid, lights, windows: [] }
  for (const [id, color, otherId] of [['blue', blue, 'orange'], ['orange', orange, 'blue']]) {
    if (!game[id]) continue
    const endpoint = panels[game[id]]
    const [x, y, z] = endpoint.target
    scene.windows.push({ id, linked: game[otherId] ? otherId : '', center: [x + 0.5 + endpoint.face[0] * 0.512, y + 1.25, z + 0.5],
      yaw: endpoint.yaw, radiusX: 0.74, radiusY: 1.22, color: color | 0 })
  }
  const steps = ['LINK THE EAST GANTRY', 'LINK THE UPPER WEST GANTRY', 'LINK THE SERVICE DECK', 'START PUMP A',
    game.pumps === 3 ? 'BOARD THE LIFT' : 'DOCK THE CUBE AT PUMP B']
  const rectangles = []
  const labels = []
  function rect(x, y, width, height, color, anchor = 'center') {
    rectangles.push({ x, y, width, height, color: color | 0, anchor })
  }
  function label(x, y, text, color) {
    labels.push({ x, y, text, color: color | 0, anchor: 'top' })
  }
  rect(-87, 13, 174, 35, 0xcb101a21, 'top')
  rect(-87, 13, 174, 1, 0xff446471, 'top')
  rect(-87, 47, 174, 1, 0xff446471, 'top')
  const heading = room?.name ?? 'SILTWORKS  /  DEEP PUMP SHAFT'
  const objective = room ? (game.open ? 'ENTER THE EXIT' : 'DOCK THE CUBE AT THE EXIT') : game.lift ? 'LIFT ASCENDING' : steps[game.stage]
  label(0, 19, heading, white)
  label(0, 32, objective, 0xffa9c1cb)
  rect(-86, 16, 3, 29, game.pumps & 1 ? blue : 0xff40525c, 'top')
  rect(83, 16, 3, 29, game.pumps & 2 ? orange : 0xff40525c, 'top')
  if (player.holdingDevice) {
    for (const [side, id, color] of [[-1, 'blue', blue], [1, 'orange', orange]]) {
      const active = player.sneaking === (id === 'orange')
      const tint = active || game[id] ? color : dim
      for (let y = -12; y <= 12; y++) {
        const x = side * Math.round(6 + 8 * Math.sqrt(1 - (y / 13) ** 2))
        rect(x - 1, y, game[id] ? 3 : 2, 1, 0xb8101a21)
        if (game[id] || Math.abs(y) % 5 < 3) rect(x, y, game[id] ? 2 : 1, 1, tint)
      }
      rect(side * 12 - 2, 17, 5, 2, game[id] ? color : dim)
    }
    rect(-1, -1, 3, 3, 0xb8121b21)
    rect(0, 0, 1, 1, target ? (player.sneaking ? orange : blue) : white)
    if (player.hitRigidBlock || prop?.holder === player.uuid) {
      const color = prop?.holder === player.uuid ? orange : white
      rect(-3, -3, 7, 1, color)
      rect(-3, 3, 7, 1, color)
      rect(-3, -2, 1, 5, color)
      rect(3, -2, 1, 5, color)
    }
  }
  scene.hud = { hideCrosshair: player.holdingDevice === true, rectangles, labels }
  return scene
}

exports.presentation = presentation
