const bounds = '0 128 79 207'
const room = {
  name: 'SILTWORKS', spawn: [39.5, 65, 145.5], yaw: -70, pitch: -18,
  hint: 'Right-click: blue. Sneak + right-click: orange. Link the white panels to reach the east gantry.'
}

function panel(x, y, z, normal) {
  return { target: [x, y, z], position: [x + 0.5 + normal, y, z + 0.5],
    yaw: -90 * normal, face: [normal, 0] }
}

const panels = {
  shaftEntry: panel(33, 65, 145, 1), shaftEast: panel(57, 78, 151, -1),
  shaftWest: panel(20, 92, 159, 1), pumpFloor: panel(37, 76, 193, -1),
  pumpBlue: panel(19, 87, 190, 1), pumpOrange: panel(64, 91, 193, -1),
}
const buttons = [[21, 88, 192]]
const cube = { id: 'pump_cube', spawn: [61.5, 93.5, 195.5], sensor: [55.5, 91, 195.5] }
const watch = buttons.slice()
const sceneSelector = '@e[tag=siltworks.scene]'
for (let x = 0; x < 80; x += 16) {
  for (let z = 128; z < 208; z += 16) watch.push([x, 65, z])
}

const build = []
function fill(x1, y1, z1, x2, y2, z2, block) {
  build.push(['fill', [x1, y1, z1, x2, y2, z2, block].join(' ')])
}
function set(x, y, z, block) {
  build.push(['setblock', [x, y, z, block].join(' ')])
}
function sign(x, y, z, text, color) {
  const label = JSON.stringify({ text, color, bold: true })
  build.push(['summon', 'text_display ' + [x, y, z].join(' ') +
    ` {billboard:"center",alignment:"center",background:0,shadow:1b,text:'${label}',Tags:["siltworks.scene"]}`])
}

// Build the cavern shell as separate planes to stay within the fill limit.
fill(0, 39, 128, 79, 39, 207, 'deepslate')
fill(0, 115, 128, 79, 115, 207, 'deepslate')
fill(0, 40, 128, 0, 114, 207, 'deepslate')
fill(79, 40, 128, 79, 114, 207, 'deepslate')
fill(1, 40, 128, 78, 114, 128, 'deepslate')
fill(1, 40, 207, 78, 114, 207, 'deepslate')
fill(1, 42, 132, 78, 42, 206, 'lava')
for (let x = 8; x <= 72; x += 8) {
  fill(x, 43, 129, x + 1, 114, 130, 'polished_deepslate')
  fill(x, 43, 205, x + 1, 114, 206, 'polished_deepslate')
  fill(x, 108, 129, x + 1, 108, 206, 'deepslate_tiles')
}
for (const x of [8, 14, 68, 74]) {
  for (const z of [139, 169, 185]) {
    fill(x, 43, z, x + 2, 106, z + 1, 'polished_deepslate')
    fill(x + 1, 72, z - 1, x + 1, 75, z - 1, 'oxidized_copper')
    set(x + 1, 76, z - 1, 'ochre_froglight')
  }
}

fill(32, 64, 134, 47, 64, 149, 'smooth_stone')
fill(34, 65, 149, 47, 65, 149, 'iron_bars')
fill(47, 65, 134, 47, 65, 148, 'iron_bars')
fill(32, 63, 142, 47, 63, 142, 'cut_copper')
for (const x of [35, 41, 45]) set(x, 64, 147, 'sea_lantern')
fill(54, 77, 149, 55, 77, 154, 'air')
fill(54, 76, 150, 55, 76, 153, 'light_gray_concrete')
fill(56, 77, 149, 57, 77, 154, 'light_gray_concrete')
fill(54, 77, 149, 55, 77, 149, 'light_gray_concrete')
fill(54, 77, 154, 55, 77, 154, 'light_gray_concrete')
fill(54, 78, 149, 57, 78, 149, 'iron_bars')
fill(54, 78, 154, 57, 78, 154, 'iron_bars')
fill(54, 75, 151, 57, 75, 152, 'cut_copper')
fill(20, 91, 155, 31, 91, 170, 'light_gray_concrete')
fill(31, 92, 155, 31, 92, 166, 'iron_bars')
fill(21, 90, 159, 30, 90, 160, 'cut_copper')
for (const z of [150, 153]) fill(54, 78, z, 54, 107, z, 'chain')
for (const x of [22, 29]) fill(x, 92, 170, x, 107, 170, 'chain')
for (let step = 0; step < 16; step++) {
  const y = 91 - step
  const z = 171 + step
  fill(23, y, z, 26, y, z, 'smooth_stone')
  set(23, y + 1, z, 'iron_bars')
  set(26, y + 1, z, 'iron_bars')
}

fill(23, 75, 187, 56, 75, 199, 'smooth_stone')
fill(23, 76, 188, 23, 76, 198, 'iron_bars')
fill(56, 76, 187, 56, 76, 199, 'iron_bars')
fill(25, 75, 192, 55, 75, 194, 'gray_concrete')
fill(19, 86, 188, 23, 86, 197, 'light_gray_concrete')
fill(20, 87, 188, 23, 87, 188, 'iron_bars')
fill(20, 87, 197, 23, 87, 197, 'iron_bars')
fill(53, 90, 190, 64, 90, 198, 'light_gray_concrete')
fill(53, 91, 198, 64, 91, 198, 'iron_bars')
fill(57, 91, 190, 64, 91, 190, 'iron_bars')
fill(36, 75, 200, 46, 75, 206, 'smooth_stone')
for (let offset = -9; offset <= 9; offset++) {
  const radius = Math.floor(Math.sqrt(100 - offset * offset))
  const y = 85 + offset
  fill(41 - radius, y, 201, 41 + radius, y, 202, 'waxed_exposed_cut_copper')
  fill(43 - radius, y, 201, 39 + radius, y, 201, 'polished_deepslate')
}
fill(36, 76, 201, 46, 80, 202, 'polished_deepslate')
fill(38, 76, 203, 38, 81, 206, 'polished_deepslate')
fill(44, 76, 203, 44, 81, 206, 'polished_deepslate')
fill(39, 76, 203, 43, 80, 206, 'air')
fill(38, 81, 203, 44, 81, 206, 'sea_lantern')
for (const x of [34, 47]) {
  fill(x, 76, 200, x, 92, 200, 'oxidized_copper')
  fill(x, 82, 199, x, 83, 199, 'ochre_froglight')
}

for (const { target: [x, y, z] } of Object.values(panels)) {
  fill(x, y, z - 2, x, y + 4, z + 2, 'polished_deepslate')
  fill(x, y, z - 1, x, y + 2, z + 1, 'quartz_block')
  fill(x, y + 3, z - 1, x, y + 3, z + 1, 'sea_lantern')
}
set(55, 76, 151, 'sea_lantern')
set(26, 91, 160, 'sea_lantern')
set(32, 75, 193, 'sea_lantern')
set(22, 86, 190, 'sea_lantern')
set(60, 90, 194, 'sea_lantern')
fill(20, 87, 192, 20, 89, 192, 'waxed_cut_copper')
set(20, 88, 192, 'sea_lantern')
set(21, 88, 192, 'polished_blackstone_button[face=wall,facing=east]')
set(20, 90, 192, 'ochre_froglight')
set(55, 90, 195, 'waxed_cut_copper')
set(55, 91, 195, 'heavy_weighted_pressure_plate')
set(55, 90, 194, 'ochre_froglight')
set(55, 90, 196, 'ochre_froglight')
sign(44, 69.7, 146.5, 'SILTWORKS / DEEP PUMP SHAFT', 'gold')
sign(54, 81.6, 151.5, 'EAST GANTRY', 'aqua')
sign(24, 95.7, 167.5, 'PUMP STATION ACCESS', 'aqua')
sign(21.35, 89.2, 192.5, 'PUMP A SWITCH', 'aqua')
sign(61, 93.8, 195.5, 'PUMP B', 'gold')
sign(55.5, 92.9, 195.5, 'CUBE DOCK', 'gold')
sign(41.5, 87.4, 199.7, 'LOWER FLOODGATE', 'gold')
sign(41.5, 82.5, 200.5, 'VAULT ACCESS', 'white')

function gate(operations, open) {
  operations.push(['fill', '39 76 201 43 79 202 ' + (open ? 'air' : 'copper_block')])
  operations.push(['fill', '39 80 201 43 80 202 ' + (open ? 'verdant_froglight' : 'ochre_froglight')])
}
gate(build, false)

function aimedPanel(player, panelSet = panels) {
  if (!player.hit) return undefined
  const [hitX, hitY, hitZ] = player.hit
  for (const [id, { target: [x, y, z] }] of Object.entries(panelSet)) {
    if (hitX === x && hitY >= y && hitY <= y + 2 && hitZ >= z - 1 && hitZ <= z + 1) return id
  }
}

const arrivalStages = { shaftEast: 1, shaftWest: 2, pumpFloor: 3, pumpBlue: 3, pumpOrange: 3 }

function arrive(game, destination) {
  game.stage = Math.max(game.stage, arrivalStages[destination] ?? 0)
}

function resetCube(operations) {
  operations.push(['setblock', '55 91 195 heavy_weighted_pressure_plate'],
    ['rigidSpawn', cube.id, cube.spawn, 'minecraft:iron_block', 0.9, 6])
}

function pumpIndicators(operations, online) {
  const [pumpA, pumpB] = [online & 1, online & 2]
  operations.push(['setblock', '20 90 192 ' + (pumpA ? 'verdant_froglight' : 'ochre_froglight')],
    ['setblock', '55 90 194 ' + (pumpB ? 'verdant_froglight' : 'ochre_froglight')],
    ['setblock', '55 90 196 ' + (pumpB ? 'verdant_froglight' : 'ochre_froglight')])
}

function cubeDocked(prop, sensor) {
  if (!prop || prop.holder) return false
  const [x, y, z] = prop.position
  const [sx, sy, sz] = sensor
  return y >= sy + 0.36 && y <= sy + 0.53 && Math.hypot(x - sx, z - sz) < 0.65
}

function update(game, powered, frame, player, operations, tell) {
  const prop = frame.rigidBlocks[cube.id]
  if (game.pumps === 0 && powered[0]) {
    game.pumps = 1
    game.stage = 4
    pumpIndicators(operations, game.pumps)
    tell(operations, player, 'Pump A online. Link the upper east pump from the service deck.', 'aqua')
  }
  if (game.pumps === 1 && cubeDocked(prop, cube.sensor)) {
    game.pumps = 3
    operations.push(['setblock', '55 91 195 heavy_weighted_pressure_plate[power=15]'])
    pumpIndicators(operations, game.pumps)
    gate(operations, true)
    tell(operations, player, 'Floodgate open. Board the lift behind the gate.', 'green')
  }
  if (prop?.position[1] < 87) resetCube(operations)
  const [x, y, z] = player.position
  return game.pumps === 3 && x >= 39 && x < 44 && y >= 76 && y < 80 && z >= 205
}

const checkpoint = { position: [33.5, 76, 193.5], yaw: 90 }
const lights = [
  { position: [34.5, 70, 145], range: 8, kelvin: 8300, intensity: 8, density: 0.018 },
  { position: [53.5, 79, 152.5], range: 9, kelvin: 6700, intensity: 14, density: 0.026 },
  { position: [27.5, 90, 162.5], range: 10, kelvin: 8200, intensity: 15, density: 0.025 },
  { position: [58.5, 70.5, 179.5], range: 15, kelvin: 2800, intensity: 23, density: 0.032 },
  { position: [40.5, 82, 197.5], range: 12, kelvin: 3500, intensity: 19, density: 0.025 },
]

exports.shaft = { bounds, room, panels, panel, watch, build, gate, aimedPanel, arrive, update, checkpoint, lights, sceneSelector, cube, cubeDocked, resetCube, pumpIndicators }
