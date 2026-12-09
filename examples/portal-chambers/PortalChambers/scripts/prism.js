const { shaft } = require('./shaft')
const bounds = '0 208 79 255'
const room = { name: 'PRISM ARRAY', spawn: [41.5, 104, 212.5], yaw: 0, pitch: 0,
  hint: 'Link the two white panels, then dock the cube at the exit.' }
const panels = {
  prismEntry: shaft.panel(34, 104, 217, 1),
  prismExit: shaft.panel(68, 110, 232, -1),
}
const cube = { id: 'prism_cube', spawn: [56.5, 112.5, 239.5], sensor: [62.5, 110, 237.5] }
const watch = []
for (let x = 0; x < 80; x += 16) {
  for (let z = 208; z < 256; z += 16) watch.push([x, 104, z])
}

const build = []
function fill(x1, y1, z1, x2, y2, z2, block) {
  build.push(['fill', [x1, y1, z1, x2, y2, z2, block].join(' ')])
}

fill(10, 84, 208, 76, 84, 255, 'polished_deepslate')
fill(10, 85, 208, 10, 123, 255, 'cyan_terracotta')
fill(76, 85, 208, 76, 123, 255, 'cyan_terracotta')
fill(11, 85, 208, 75, 123, 208, 'light_gray_concrete')
fill(11, 85, 255, 75, 123, 255, 'light_gray_concrete')
fill(10, 124, 208, 76, 124, 255, 'smooth_quartz')
fill(39, 104, 208, 43, 108, 208, 'air')

for (const x of [16, 27, 48, 71]) {
  fill(x, 85, 209, x, 123, 211, 'oxidized_cut_copper')
  fill(x, 85, 252, x, 123, 254, 'oxidized_cut_copper')
  fill(x, 123, 211, x, 123, 252, 'sea_lantern')
  fill(x, 85, 212, x + 1, 85, 251, 'cyan_stained_glass')
}
for (const z of [215, 226, 249]) {
  fill(11, 97, z, 13, 114, z + 1, 'oxidized_cut_copper')
  fill(73, 97, z, 75, 114, z + 1, 'oxidized_cut_copper')
  fill(14, 111, z, 14, 115, z + 1, 'sea_lantern')
  fill(72, 111, z, 72, 115, z + 1, 'sea_lantern')
}

fill(34, 103, 211, 47, 103, 222, 'smooth_quartz')
fill(34, 102, 214, 47, 102, 219, 'waxed_oxidized_cut_copper')
fill(36, 103, 221, 46, 103, 221, 'sea_lantern')
fill(34, 104, 212, 34, 104, 222, 'iron_bars')
fill(34, 104, 222, 47, 104, 222, 'iron_bars')
fill(47, 104, 213, 47, 104, 221, 'iron_bars')
fill(38, 103, 215, 44, 103, 215, 'cyan_concrete')
fill(53, 109, 228, 68, 109, 246, 'smooth_quartz')
fill(53, 108, 232, 68, 108, 241, 'waxed_oxidized_cut_copper')
fill(54, 109, 229, 67, 109, 229, 'sea_lantern')
fill(54, 109, 245, 67, 109, 245, 'sea_lantern')
fill(53, 110, 228, 53, 110, 246, 'iron_bars')
fill(54, 110, 228, 68, 110, 228, 'iron_bars')
fill(54, 110, 246, 68, 110, 246, 'iron_bars')

for (const { target: [x, y, z] } of Object.values(panels)) {
  fill(x, y, z - 2, x, y + 4, z + 2, 'gray_concrete')
  fill(x, y, z - 1, x, y + 2, z + 1, 'quartz_block')
  fill(x, y + 3, z - 1, x, y + 3, z + 1, 'sea_lantern')
}

fill(68, 110, 229, 68, 110, 229, 'iron_bars')
fill(68, 110, 240, 68, 110, 245, 'iron_bars')
fill(67, 109, 233, 74, 109, 241, 'smooth_quartz')
fill(69, 110, 233, 74, 114, 234, 'light_gray_concrete')
fill(69, 110, 240, 74, 114, 241, 'light_gray_concrete')
fill(69, 114, 235, 74, 114, 239, 'sea_lantern')
fill(62, 109, 237, 62, 109, 237, 'waxed_cut_copper')

function sign(x, y, z, text) {
  const label = JSON.stringify({ text, color: 'aqua', bold: true })
  build.push(['summon', 'text_display ' + [x, y, z].join(' ') +
    " {billboard:center,background:0,shadow:1b,text:'" + label + "',Tags:[prism.scene]}"])
}
sign(41.5, 108.2, 216.5, 'PRISM ARRAY')
sign(62.5, 111.9, 237.5, 'CUBE DOCK')
sign(68.5, 114.2, 237.5, 'EXIT')

function gate(operations, open) {
  operations.push(['fill', '69 110 235 69 113 239 ' + (open ? 'air' : 'iron_block')],
    ['setblock', '68 114 237 ' + (open ? 'verdant_froglight' : 'ochre_froglight')])
}

function resetCube(operations) {
  operations.push(['setblock', '62 110 237 heavy_weighted_pressure_plate'],
    ['rigidSpawn', cube.id, cube.spawn, 'minecraft:iron_block', 0.9, 6])
}

const lights = [
  { position: [40, 107, 218], range: 11, kelvin: 6200, intensity: 12, density: 0.024 },
  { position: [53, 104, 231], range: 17, kelvin: 8900, intensity: 19, density: 0.026 },
  { position: [63, 115, 237], range: 14, kelvin: 4400, intensity: 17, density: 0.019 },
]

function update(game, prop, player, operations) {
  if (prop?.position[1] < 100) resetCube(operations)
  if (!game.open && shaft.cubeDocked(prop, cube.sensor)) {
    game.open = true
    operations.push(['setblock', '62 110 237 heavy_weighted_pressure_plate[power=15]'])
    gate(operations, true)
  }
  const [x, y, z] = player.position
  return game.open && x >= 72 && y >= 110 && y < 114 && z >= 235 && z < 240
}

exports.prism = { bounds, room, panels, watch, build, cube, gate, resetCube, lights, update }
