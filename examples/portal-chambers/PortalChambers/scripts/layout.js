function sign(position, text, color) {
  const label = JSON.stringify({ text, color, bold: true })
  return ['summon', `text_display ${position} {billboard:"center",alignment:"center",background:0,shadow:1b,text:'${label}',Tags:["pc.scene"]}`]
}

const carousel = [
  ["fill", "0 64 0 22 73 26 smooth_quartz hollow"],
  ["fill", "1 64 1 21 64 25 polished_andesite"],
  ["fill", "1 64 12 11 64 14 light_gray_concrete"],
  ["fill", "8 64 3 8 64 23 cyan_terracotta"],
  ["fill", "0 65 1 0 65 25 polished_deepslate"],
  ["fill", "12 65 1 12 71 25 gray_stained_glass"],
  ["fill", "12 65 1 12 65 25 polished_deepslate"],
  ["fill", "12 70 1 12 72 25 polished_deepslate"],
  ["fill", "13 65 8 21 72 8 smooth_quartz"],
  ["fill", "13 65 16 21 72 16 smooth_quartz"],
  ["fill", "13 64 1 21 64 7 light_gray_concrete"],
  ["fill", "13 64 9 21 64 15 light_gray_concrete"],
  ["fill", "13 64 17 21 64 25 light_gray_concrete"],
  ["fill", "5 72 2 5 72 24 sea_lantern"],
  ["fill", "16 72 2 16 72 7 sea_lantern"],
  ["fill", "16 72 9 16 72 15 sea_lantern"],
  ["fill", "19 72 17 19 72 25 sea_lantern"],
  ["fill", "0 65 12 0 68 14 polished_deepslate"],
  ["fill", "0 65 13 0 66 13 white_concrete"],
  ["setblock", "0 67 13 ochre_froglight"],
  ["fill", "22 65 3 22 68 5 polished_deepslate"],
  ["fill", "22 65 4 22 66 4 white_concrete"],
  ["fill", "22 65 11 22 68 13 polished_deepslate"],
  ["fill", "22 65 12 22 66 12 white_concrete"],
  ["fill", "22 65 20 22 68 22 polished_deepslate"],
  ["fill", "22 65 21 22 66 21 white_concrete"],
  // A full-height partition separates the portal alcove from the exit.
  ["fill", "16 65 17 16 72 25 polished_deepslate"],
  ["fill", "16 65 21 16 67 22 orange_concrete"],
  ["fill", "16 68 21 16 68 22 ochre_froglight"],
  ["fill", "13 64 21 21 64 22 white_concrete"],
  ["fill", "18 65 1 18 65 2 moss_block"],
  ["setblock", "18 66 1 azalea"],
  ["setblock", "11 65 25 moss_carpet"],
  ["setblock", "10 65 25 moss_carpet"],
  ["fill", "17 64 11 19 64 13 orange_terracotta"],
  ["setblock", "18 65 12 heavy_weighted_pressure_plate"],
  sign("13 67.8 4.5", "01  /  CUBE STORAGE", "aqua"),
  sign("13 67.8 12.5", "02  /  BUTTON", "gold"),
  sign("13 67.8 21.5", "03  /  EXIT", "white"),
]

const gun = [
  ["fill", "0 63 32 24 78 59 smooth_quartz hollow"],
  ["fill", "1 63 33 23 63 58 polished_deepslate"],
  ["fill", "1 64 33 7 64 56 light_gray_concrete"],
  ["fill", "8 64 33 8 68 58 gray_concrete"],
  ["fill", "8 68 40 14 68 51 light_gray_concrete"],
  ["fill", "8 68 40 8 68 51 cyan_terracotta"],
  ["fill", "9 69 39 13 72 39 polished_deepslate"],
  ["fill", "11 69 39 11 70 39 white_concrete"],
  ["setblock", "11 71 39 ochre_froglight"],
  ["fill", "18 72 39 23 72 57 light_gray_concrete"],
  ["fill", "18 72 39 18 72 57 cyan_terracotta"],
  ["fill", "0 65 38 0 68 40 polished_deepslate"],
  ["fill", "0 65 39 0 66 39 white_concrete"],
  ["setblock", "0 67 39 sea_lantern"],
  ["fill", "24 73 44 24 76 46 polished_deepslate"],
  ["fill", "24 73 45 24 74 45 white_concrete"],
  ["setblock", "24 75 45 sea_lantern"],
  ["fill", "4 77 33 4 77 57 sea_lantern"],
  ["fill", "15 77 33 15 77 57 sea_lantern"],
  ["fill", "22 77 33 22 77 57 sea_lantern"],
  ["fill", "21 73 55 23 76 57 polished_deepslate hollow"],
  ["fill", "22 73 55 22 75 55 air"],
  ["setblock", "22 76 55 sea_lantern"],
  ["setblock", "22 72 56 white_concrete"],
  sign("22.5 76.65 54.9", "EXIT", "green"),
]

const furnace = [
  ["fill", "0 59 67 28 78 109 smooth_quartz hollow"],
  ["fill", "1 59 68 27 59 108 polished_blackstone"],
  ["fill", "1 60 68 27 60 108 lava"],
  ["fill", "0 61 68 0 64 108 polished_blackstone_bricks"],
  ["fill", "28 61 68 28 64 108 polished_blackstone_bricks"],
  ["fill", "1 64 68 14 64 75 light_gray_concrete"],
  ["fill", "1 64 75 14 64 75 orange_concrete"],
  ["fill", "13 64 83 27 64 89 light_gray_concrete"],
  ["fill", "13 64 83 27 64 83 orange_concrete"],
  ["fill", "13 64 89 27 64 89 orange_concrete"],
  ["fill", "1 64 99 18 64 108 light_gray_concrete"],
  ["fill", "1 64 99 18 64 99 orange_concrete"],
  ["fill", "1 63 93 10 74 93 polished_deepslate"],
  ["fill", "1 76 93 27 76 93 cut_copper"],
  ["fill", "1 69 68 1 69 108 polished_deepslate"],
  ["fill", "27 69 68 27 69 108 polished_deepslate"],
  ["fill", "6 77 68 6 77 108 sea_lantern"],
  ["fill", "23 77 68 23 77 108 sea_lantern"],
  ["fill", "0 65 69 0 68 71 polished_deepslate"],
  ["fill", "0 65 70 0 66 70 white_concrete"],
  ["fill", "28 65 84 28 68 86 polished_deepslate"],
  ["fill", "28 65 85 28 66 85 white_concrete"],
  ["fill", "0 65 100 0 68 102 polished_deepslate"],
  ["fill", "0 65 101 0 66 101 white_concrete"],
  ["fill", "11 65 105 15 69 108 polished_deepslate hollow"],
  ["fill", "12 65 105 14 68 105 air"],
  ["fill", "12 69 105 14 69 105 sea_lantern"],
  ["fill", "12 64 105 14 64 107 cyan_terracotta"],
  sign("13.5 69.65 104.9", "TESTING COMPLETE", "green"),
]

for (const [z, label, color] of [[4, 'CUBE', 'aqua'], [12, 'BUTTON', 'gold'], [21, 'EXIT', 'white']]) {
  carousel.push(['fill', `8 65 ${z} 8 66 ${z} polished_deepslate`])
  carousel.push(['setblock', `7 66 ${z} stone_button[face=wall,facing=west]`])
  carousel.push(['setblock', `8 67 ${z} sea_lantern`])
  carousel.push(sign(`7.62 67.65 ${z + 0.5}`, label, color))
}

exports.build = [...carousel, ...gun, ...furnace]
