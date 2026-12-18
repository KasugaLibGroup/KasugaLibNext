const bottom = 76
const top = 104
const seat = '@e[type=armor_stand,tag=pc.lift,limit=1]'
const displays = '@e[type=block_display,tag=pc.lift]'
const entities = '@e[tag=pc.lift]'
const landing = [41.5, top, 212.5]
const build = [
  ['fill', '39 76 203 43 108 206 air'],
  ['fill', '38 76 203 38 109 206 cut_copper'],
  ['fill', '44 76 203 44 109 206 cut_copper'],
  ['fill', '38 80 203 44 109 203 gray_concrete'],
  ['fill', '38 109 203 44 109 207 smooth_quartz'],
  ['fill', '39 104 207 43 108 207 air'],
  ['fill', '38 103 207 44 103 212 smooth_quartz'],
  ['fill', '38 104 207 38 108 212 smooth_quartz'],
  ['fill', '44 104 207 44 108 212 smooth_quartz'],
  ['fill', '38 109 207 44 109 212 sea_lantern'],
]
for (let y = 80; y < top; y += 6) {
  build.push(['fill', '38 ' + y + ' 204 38 ' + y + ' 206 sea_lantern'],
    ['fill', '44 ' + y + ' 204 44 ' + y + ' 206 sea_lantern'])
}

function shutter(operations, closed) {
  operations.push(['fill', '39 76 203 43 79 203 ' + (closed ? 'iron_block' : 'air')])
}

function display(operations, block, translation, scale) {
  const floats = values => values.map(value => value + 'f').join(',')
  operations.push(['summon', 'block_display 41.5 76 205.5 {Tags:["pc.lift"],teleport_duration:3,' +
    'block_state:{Name:"minecraft:' + block + '"},transformation:{translation:[' + floats(translation) + '],scale:[' +
    floats(scale) + '],left_rotation:[0f,0f,0f,1f],right_rotation:[0f,0f,0f,1f]}}'])
}

function start(game, operations, player, tick) {
  game.lift = { elapsed: 0, tick }
  shutter(operations, true)
  operations.push(['kill', entities], ['summon', 'armor_stand 41.5 76 205.5 ' +
    '{Tags:["pc.lift"],Invisible:1b,Marker:1b,NoGravity:1b,Invulnerable:1b}'])
  display(operations, 'waxed_cut_copper', [-2.49, -0.25, -1.49], [4.98, 0.25, 2.98])
  display(operations, 'sea_lantern', [-2.45, 0, -1.45], [0.2, 0.04, 2.9])
  display(operations, 'sea_lantern', [2.25, 0, -1.45], [0.2, 0.04, 2.9])
  operations.push(['ride', player.name + ' mount ' + seat],
    ['playsound', 'minecraft:block.piston.extend master ' + player.name + ' 41.5 76 205.5 0.8 0.7'])
}

function advance(game, operations, player, tick) {
  const ride = game.lift
  ride.elapsed += Math.min(5, Math.max(0, tick - ride.tick))
  ride.tick = tick
  const t = Math.min(1, Math.max(0, (ride.elapsed - 8) / 76))
  const y = bottom + (top - bottom) * t * t * (3 - 2 * t)
  operations.push(['tp', seat + ' 41.5 ' + y + ' 205.5'], ['tp', displays + ' 41.5 ' + y + ' 205.5'],
    ['ride', player.name + ' mount ' + seat])
  return ride.elapsed >= 89
}

function clear(operations) {
  operations.push(['kill', entities])
  shutter(operations, false)
}

exports.lift = { build, landing, start, advance, clear }
