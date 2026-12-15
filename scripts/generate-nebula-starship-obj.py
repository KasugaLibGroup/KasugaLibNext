#!/usr/bin/env python3
"""Generate the Nebula starship and Shuttle Seven OBJs with their shared MTL.

Canonical axes match NebulaFlight and NebulaTextures:
  +Y up, +Z forward, twin nozzle centres at x=+/-0.116, y=0.054,
  nozzle plane z=-0.56, and conservative local half extents (0.42, 0.23, 0.66).
"""

from __future__ import annotations

from dataclasses import dataclass
from math import asin, atan2, cos, pi, sin
from pathlib import Path
import struct
import zlib


ROOT = Path(__file__).resolve().parents[1]
ASSET_DIR = ROOT / "modules/modelling/src/contentTesting/resources/assets/lattice_demo/models"
OBJ_PATH = ASSET_DIR / "constitution_starship.obj"
MTL_PATH = ASSET_DIR / "constitution_starship.mtl"
SHUTTLE_PATH = ASSET_DIR / "shuttle_seven.obj"
STATION_PATH = ASSET_DIR / "orbital_berth.obj"
METRES = 725 / 1.1331
DECK = 3.6 / METRES
PANE = 1.45 / METRES
BAY_X, BAY_Y = 1.32, 1.10


@dataclass(frozen=True)
class Material:
    diffuse: tuple[float, float, float]
    emission: tuple[float, float, float]
    roughness: float


MATERIALS = {
    "hull_dark": Material((0.036, 0.044, 0.057), (0.0, 0.0, 0.0), 0.82),
    "hull_mid": Material((0.076, 0.089, 0.109), (0.0, 0.0, 0.0), 0.73),
    "trim_titanium": Material((.105, .118, .132), (0, 0, 0), .37),
    "trim_stripe": Material((.56, .39, .15), (0, 0, 0), .53),
    "trim_sill": Material((.11, .13, .16), (0, 0, 0), .28),
    "bay_panel": Material((.142, .159, .18), (0, 0, 0), .43),
    "flight_deck": Material((.115, .128, .145), (0, 0, 0), .47),
    "conduit_rack": Material((.070, .081, .096), (0, 0, 0), .51),
    "thermal_quilt": Material((.158, .145, .130), (0, 0, 0), .42),
    "hull_light": Material((0.118, 0.133, 0.158), (0.0, 0.0, 0.0), 0.68),
    "trim_dark": Material((0.015, 0.021, 0.029), (0.0, 0.0, 0.0), 0.88),
    "hull_station_ivory": Material((.205, .201, .182), (0, 0, 0), .63),
    "hull_station_grey": Material((.126, .139, .151), (0, 0, 0), .66),
    "hull_radiator": Material((.087, .103, .127), (0, 0, 0), .80),
    "coil_blue": Material((0.032, 0.190, 0.590), (0.025, 0.135, 0.390), 0.46),
    "collector_blue": Material((.038,.174,.414),(.044,.212,.647),.19),
    "fin_skin": Material((.207,.218,.234),(0,0,0),.44),
    "fin_inner": Material((.046,.061,.083),(0,0,0),.51),
    "fin_piston": Material((.12,.143,.16),(0,0,0),.32),
    "rotor_blade": Material((.09,.154,.24),(0,0,0),.31),
    "impulse_red": Material((0.340, 0.035, 0.007), (0.060, 0.004, 0.001), 0.57),
    "window_warm": Material((0.380, 0.300, 0.155), (0.120, 0.085, 0.032), 0.62),
    "window_cool": Material((0.080, 0.185, 0.265), (0.018, 0.060, 0.105), 0.58),
    "hangar_dark": Material((0.006, 0.009, 0.014), (0.004, 0.012, 0.025), 0.91),
    "deflector_blue": Material((0.033, 0.168, 0.455), (0.014, 0.080, 0.220), 0.43),
    "nozzle_dark": Material((0.014, 0.020, 0.028), (0.005, 0.018, 0.040), 0.75),
    "hull_silver": Material((.167, .180, .198), (0, 0, 0), .58),
    "hull_alloy": Material((.151, .166, .184), (0, 0, 0), .60),
    "hull_graphite": Material((.063, .079, .100), (0, 0, 0), .62),
    "hull_satin": Material((.100, .114, .132), (0, 0, 0), .64),
    "window_frost": Material((.52, .66, .72), (.40, .54, .61), .33),
    "window_dusk": Material((.19, .27, .31), (.13, .19, .24), .4),
    "window_linen": Material((.68, .53, .34), (.61, .45, .24), .38),
    "deflector_rib": Material((.03, .09, .14), (.015, .055, .095), .44),
    "deflector_spoke": Material((.062, .355, .486), (.075, .374, .55), .34),
    "hull_plating": Material((.144, .160, .180), (0, 0, 0), .64),
    "window_cabin": Material((.65, .49, .275), (.46, .32, .17), .55),
    "registry_ink": Material((.007, .010, .016), (0, 0, 0), .49),
    "trim_ink": Material((.004, .007, .014), (0, 0, 0), .52),
    "trim_carmine": Material((.18, .047, .032), (0, 0, 0), .57),
    "trim_brass": Material((.39, .215, .064), (0, 0, 0), .39),
    "trim_pearl": Material((.26, .29, .32), (0, 0, 0), .48),
    "trim_glass": Material((.006, .023, .036), (0, .018, .031), .31),
    "window_amber": Material((.95, .31, .045), (1.45, .33, .04), .4),
    "window_ice": Material((.42, .76, .97), (.4, .87, 1.3), .33),
    "window_green": Material((.018, .76, .36), (0, 1.15, .14), .3),
    "window_red": Material((.94, .036, .009), (1.42, .03, .01), .32),
    "door_upper": Material((.116, .132, .161), (0, 0, 0), .59),
    "door_lower": Material((.092, .107, .134), (0, 0, 0), .59),
    "engine_ring": Material((.075, .53, .97), (.05, .31, .76), .37),
    "shuttle_drive": Material((.09, .53, 1), (.2, .72, 1.6), .35),
}


# Preserve each plate's base finish. A named family selects its physical
# detail sheet without a position threshold cutting across a curved shell.
PANEL_FAMILIES = {
    "primary": ("saucer_top", "saucer_tiles", "saucer_lower"),
    "pressure": ("engineering_hull", "neck", "dorsal_trunk", "keel_fairing", "pylon_saddle"),
    "wing": ("pylon_left", "pylon_right", "pylon_collar"),
    "drive": ("nacelle_left", "nacelle_right", "collector_hood", "cowl_facet"),
}
PANEL_GROUPS = {group: family for family, groups in PANEL_FAMILIES.items() for group in groups}


def add(a: tuple[float, float, float], b: tuple[float, float, float]):
    return a[0] + b[0], a[1] + b[1], a[2] + b[2]


def sub(a: tuple[float, float, float], b: tuple[float, float, float]):
    return a[0] - b[0], a[1] - b[1], a[2] - b[2]


def mul(a: tuple[float, float, float], s: float):
    return a[0] * s, a[1] * s, a[2] * s


def dot(a: tuple[float, float, float], b: tuple[float, float, float]):
    return a[0] * b[0] + a[1] * b[1] + a[2] * b[2]


def cross(a: tuple[float, float, float], b: tuple[float, float, float]):
    return a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]


def unit(a: tuple[float, float, float]):
    length = sum(v * v for v in a) ** 0.5
    if length < 1e-12:
        raise ValueError("Cannot normalize zero vector")
    return tuple(v / length for v in a)


class Mesh:
    def __init__(self):
        self.vertices: list[tuple[float, float, float]] = []
        self.normals: list[tuple[float, float, float]] = []
        self.uvs: list[tuple[float, float]] = []
        self.faces: list[tuple[int, int, int, str, str]] = []
        self.indices = {}

    def attach(self, part, scale, pivot, destination):
        """Fit a complete assembly, including its decals. Transform normals by inverse transpose."""
        offset = len(self.vertices)
        for p, normal, uv in zip(part.vertices, part.normals, part.uvs):
            self.vertices.append(tuple(destination[i] + scale[i] * (p[i] - pivot[i]) for i in range(3)))
            self.normals.append(unit(tuple(normal[i] / scale[i] for i in range(3))))
            self.uvs.append(uv)
        for a, b, c, material, group in part.faces:
            self.faces.append((a + offset, b + offset, c + offset, material, group))

    def triangle(self, p0, p1, p2, n0, n1, n2, material: str, group: str, uvs=None):
        if group in PANEL_GROUPS and material.startswith("hull_"):
            parent = MATERIALS[material]
            material = PANEL_GROUPS[group] + "_" + material.removeprefix("hull_")
            MATERIALS[material] = parent
        n0, n1, n2 = unit(n0), unit(n1), unit(n2)
        face = cross(sub(p1, p0), sub(p2, p0))
        if dot(face, add(add(n0, n1), n2)) < 0:
            p1, p2, n1, n2 = p2, p1, n2, n1
            if uvs is not None:
                uvs = uvs[0], uvs[2], uvs[1]
        if dot(cross(sub(p1, p0), sub(p2, p0)), cross(sub(p1, p0), sub(p2, p0))) <= 1e-16:
            raise ValueError(f"Degenerate triangle in {group}")
        faceNormal = unit(cross(sub(p1, p0), sub(p2, p0)))
        axis = max(range(3), key=lambda i: abs(faceNormal[i]))
        indices = []
        for corner, (p, n) in enumerate(((p0, n0), (p1, n1), (p2, n2))):
            if uvs is not None:
                uv = uvs[corner]
            elif axis == 0:
                uv = (p[2] * 2.0 + .31, p[1] * 2.0 + .17)
            elif axis == 1:
                uv = (p[0] * 2.0 + .13, p[2] * 2.0 + .27)
            else:
                uv = (p[0] * 2.0 + .19, p[1] * 2.0 + .23)
            key = p, n, uv
            if key not in self.indices:
                self.indices[key] = len(self.vertices)
                self.vertices.append(p)
                self.normals.append(n)
                self.uvs.append(uv)
            indices.append(self.indices[key])
        self.faces.append((*indices, material, group))

    def quad(self, p0, p1, p2, p3, n0, n1, n2, n3, material: str, group: str, uvs=None):
        self.triangle(p0, p1, p2, n0, n1, n2, material, group, None if uvs is None else uvs[:3])
        self.triangle(p0, p2, p3, n0, n2, n3, material, group,
                      None if uvs is None else (uvs[0], uvs[2], uvs[3]))

    @staticmethod
    def write_materials():
        ASSET_DIR.mkdir(parents=True, exist_ok=True)
        with MTL_PATH.open("w", encoding="utf-8", newline="\n") as out:
            out.write("# Nebula standalone Constitution-inspired starship materials\n")
            for name, material in MATERIALS.items():
                out.write(f"\nnewmtl {name}\n")
                out.write("Kd %.6f %.6f %.6f\n" % material.diffuse)
                out.write("Ke %.6f %.6f %.6f\n" % material.emission)
                out.write("Ks %.6f %.6f %.6f\n" % ((0.10, 0.12, 0.15) if material.roughness > 0.6 else (0.25, 0.33, 0.42)))
                out.write(f"Ns {max(2.0, (1.0 - material.roughness) * 96.0):.3f}\n")
                out.write(f"Pr {material.roughness:.3f}\n")
                out.write("d 1.0\n")
                out.write("map_Kd constitution_starship_imagegen_basecolor.png\n")
                out.write("map_Bump constitution_starship_normal.png\n")
                out.write("map_Pr constitution_starship_metallic_roughness.png\n")
                out.write("map_Ke constitution_starship_emissive.png\n")

    def write(self, path):
        with path.open("w", encoding="utf-8", newline="\n") as out:
            out.write(f"# Nebula {path.stem}, +Y up, +Z forward\n")
            out.write("mtllib constitution_starship.mtl\n")
            for p in self.vertices:
                out.write("v %.6f %.6f %.6f\n" % p)
            for n in self.normals:
                out.write("vn %.6f %.6f %.6f\n" % n)
            for uv in self.uvs:
                out.write("vt %.6f %.6f\n" % uv)
            current_group = None
            current_material = None
            for a, b, c, material, group in self.faces:
                if group != current_group:
                    out.write(f"g {group}\n")
                    current_group = group
                if material != current_material:
                    out.write(f"usemtl {material}\n")
                    current_material = material
                out.write(f"f {a + 1}/{a + 1}/{a + 1} {b + 1}/{b + 1}/{b + 1} {c + 1}/{c + 1}/{c + 1}\n")
        return len(self.faces)


def periodic_noise(x: int, y: int, period: int, seed: int) -> float:
    x %= period
    y %= period
    value = (x * 374761393 + y * 668265263 + seed * 69069) & 0xffffffff
    value = ((value ^ (value >> 13)) * 1274126177) & 0xffffffff
    return ((value ^ (value >> 16)) & 0xffff) / 65535.0


def png(path: Path, width: int, height: int, rows):
    raw = bytearray()
    for y in range(height):
        raw.append(0)
        for r, g, b, a in rows(y):
            raw.extend((r, g, b, a))

    def chunk(kind: bytes, data: bytes):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data) & 0xffffffff)

    data = b"\x89PNG\r\n\x1a\n"
    data += chunk(b"IHDR", struct.pack(">IIBBBBB", width, height, 8, 6, 0, 0, 0))
    data += chunk(b"IDAT", zlib.compress(bytes(raw), 9))
    data += chunk(b"IEND", b"")
    path.write_bytes(data)


def height_sample(u: float, v: float) -> float:
    x, y = int(u * 512), int(v * 512)
    plate_x, plate_y = x // 32, y // 32
    plate = periodic_noise(plate_x, plate_y, 16, 17)
    seam_x = min((x % 32) / 32.0, 1.0 - (x % 32) / 32.0)
    seam_y = min((y % 32) / 32.0, 1.0 - (y % 32) / 32.0)
    seam = min(seam_x, seam_y)
    seam_depth = 1.0 - smooth(0.0, .035, seam)
    micro = periodic_noise(x // 2, y // 2, 256, 29)
    brushed = .5 + .5 * sin((x + y * .35) * .34 + micro * 2.2)
    return .62 + plate * .10 + brushed * .04 - seam_depth * .22


def smooth(edge0: float, edge1: float, x: float) -> float:
    t = max(0.0, min(1.0, (x - edge0) / (edge1 - edge0)))
    return t * t * (3.0 - 2.0 * t)


def write_pbr_textures():
    size = 512
    albedo_rows = []
    normal_rows = []
    orm_rows = []
    emissive_rows = []
    for y in range(size):
        albedo_rows.append([])
        normal_rows.append([])
        orm_rows.append([])
        emissive_rows.append([])
        for x in range(size):
            plate_x, plate_y = x // 32, y // 32
            plate = periodic_noise(plate_x, plate_y, 16, 5)
            grain = periodic_noise(x // 2, y // 2, 256, 11)
            seam_x = min((x % 32) / 32.0, 1.0 - (x % 32) / 32.0)
            seam_y = min((y % 32) / 32.0, 1.0 - (y % 32) / 32.0)
            seam = min(seam_x, seam_y)
            seam_depth = 1.0 - smooth(0.0, .035, seam)
            base = int(132 + plate * 70 + grain * 20 - seam_depth * 80)
            albedo_rows[-1].append((base, base, min(255, base + 3), 255))

            dx = (height_sample((x + 1) / size, y / size) - height_sample((x - 1) / size, y / size)) * 2.8
            dy = (height_sample(x / size, (y + 1) / size) - height_sample(x / size, (y - 1) / size)) * 2.8
            normal = unit((-dx, -dy, 1.0))
            normal_rows[-1].append(tuple(max(0, min(255, round((c * .5 + .5) * 255))) for c in normal) + (255,))

            metal = int(96 + plate * 44 - seam_depth * 18)
            roughness = int(112 + grain * 64 + seam_depth * 45)
            ao = int(222 - seam_depth * 105 - grain * 15)
            orm_rows[-1].append((metal, roughness, ao, 255))

            glow = int(205 + grain * 35 - seam_depth * 28)
            emissive_rows[-1].append((glow, glow, glow, 255))

    png(ASSET_DIR / "constitution_starship_basecolor.png", size, size, lambda y: albedo_rows[y])
    png(ASSET_DIR / "constitution_starship_normal.png", size, size, lambda y: normal_rows[y])
    png(ASSET_DIR / "constitution_starship_metallic_roughness.png", size, size, lambda y: orm_rows[y])
    png(ASSET_DIR / "constitution_starship_emissive.png", size, size, lambda y: emissive_rows[y])


def add_lathe_y(mesh: Mesh, center_z: float, profile, segment_materials, segment_groups,
                radial_steps=48):
    """Revolve a top-to-bottom (radius, y) profile around Y."""
    segment_normals = []
    for (r0, y0), (r1, y1) in zip(profile, profile[1:]):
        segment_normals.append(unit((- (y1 - y0), r1 - r0)))

    point_normals = []
    for i in range(len(profile)):
        adjacent = []
        if i > 0:
            adjacent.append(segment_normals[i - 1])
        if i < len(profile) - 1:
            adjacent.append(segment_normals[i])
        nr = sum(n[0] for n in adjacent)
        ny = sum(n[1] for n in adjacent)
        point_normals.append(unit((nr, ny)))

    # Average normals on gently rolling sections. A tight reveal needs a crease,
    # otherwise reflections from its upright edge bleed across an entire deck.
    def normal(segment, point, c, s):
        nr, ny = point_normals[point]
        if segment_normals[segment][0] * nr + segment_normals[segment][1] * ny < .94:
            nr, ny = segment_normals[segment]
        return nr*c, ny, nr*s

    for seg, ((r0, y0), (r1, y1)) in enumerate(zip(profile, profile[1:])):
        material = segment_materials[seg]
        group = segment_groups[seg]
        for j in range(radial_steps):
            a0, a1 = 2 * pi * j / radial_steps, 2 * pi * (j + 1) / radial_steps
            c0, s0, c1, s1 = cos(a0), sin(a0), cos(a1), sin(a1)
            p00 = (r0 * c0, y0, center_z + r0 * s0)
            p01 = (r0 * c1, y0, center_z + r0 * s1)
            p10 = (r1 * c0, y1, center_z + r1 * s0)
            p11 = (r1 * c1, y1, center_z + r1 * s1)
            n00, n01 = normal(seg, seg, c0, s0), normal(seg, seg, c1, s1)
            n10, n11 = normal(seg, seg + 1, c0, s0), normal(seg, seg + 1, c1, s1)
            if r0 < 1e-8:
                mesh.triangle(p00, p10, p11, n00, n10, n11, material, group)
            elif r1 < 1e-8:
                mesh.triangle(p00, p10, p01, n00, n10, n01, material, group)
            else:
                mesh.quad(p00, p10, p11, p01, n00, n10, n11, n01, material, group)


def add_lathe_z(mesh: Mesh, center_x: float, center_y: float, profile, segment_materials,
                segment_groups, radial_steps=32, open_stern=False, smooth_profile=False, open_bow=False):
    """Revolve a (z, radius) profile around Z, optionally leaving the rear open."""
    slopes = [unit((z1-z0, r0-r1)) for (z0, r0), (z1, r1) in zip(profile, profile[1:])]

    def normal(segment, other, c, s):
        radial, axial = slopes[segment]
        if smooth_profile and 0 <= other < len(slopes):
            r, z = slopes[other]
            if r*radial + z*axial > .76:
                radial, axial = unit((radial + r, axial + z))
        return radial*c, radial*s, axial

    for seg, ((z0, r0), (z1, r1)) in enumerate(zip(profile, profile[1:])):
        material = segment_materials[seg]
        group = segment_groups[seg]
        for j in range(radial_steps):
            a0, a1 = 2 * pi * j / radial_steps, 2 * pi * (j + 1) / radial_steps
            c0, s0, c1, s1 = cos(a0), sin(a0), cos(a1), sin(a1)
            n0, n1 = normal(seg, seg-1, c0, s0), normal(seg, seg-1, c1, s1)
            m0, m1 = normal(seg, seg+1, c0, s0), normal(seg, seg+1, c1, s1)
            p00 = (center_x + r0 * c0, center_y + r0 * s0, z0)
            p01 = (center_x + r0 * c1, center_y + r0 * s1, z0)
            p10 = (center_x + r1 * c0, center_y + r1 * s0, z1)
            p11 = (center_x + r1 * c1, center_y + r1 * s1, z1)
            if r0 < 1e-8:
                mesh.triangle(p00, p10, p11, n0, m0, m1, material, group)
            elif r1 < 1e-8:
                mesh.triangle(p00, p10, p01, n0, m0, n1, material, group)
            else:
                mesh.quad(p00, p10, p11, p01, n0, m0, m1, n1, material, group)

    z0, r0 = profile[0]
    z1, r1 = profile[-1]
    if r0 > 1e-8 and not open_stern:
        group = segment_groups[0]
        material = segment_materials[0]
        center = (center_x, center_y, z0)
        for j in range(radial_steps):
            a0, a1 = 2 * pi * j / radial_steps, 2 * pi * (j + 1) / radial_steps
            p0 = (center_x + r0 * cos(a0), center_y + r0 * sin(a0), z0)
            p1 = (center_x + r0 * cos(a1), center_y + r0 * sin(a1), z0)
            mesh.triangle(center, p0, p1, (0, 0, -1), (0, 0, -1), (0, 0, -1), material, group)
    if r1 > 1e-8 and not open_bow:
        group = segment_groups[-1]
        material = segment_materials[-1]
        center = (center_x, center_y, z1)
        for j in range(radial_steps):
            a0, a1 = 2 * pi * j / radial_steps, 2 * pi * (j + 1) / radial_steps
            p0 = (center_x + r1 * cos(a0), center_y + r1 * sin(a0), z1)
            p1 = (center_x + r1 * cos(a1), center_y + r1 * sin(a1), z1)
            mesh.triangle(center, p0, p1, (0, 0, 1), (0, 0, 1), (0, 0, 1), material, group)


def add_cylinder_patch_z(mesh: Mesh, center_x: float, z0: float, z1: float, radius: float,
                         center_y: float, theta0: float, theta1: float, material: str, group: str,
                         angular_steps=5):
    for i in range(angular_steps):
        a0 = theta0 + (theta1 - theta0) * i / angular_steps
        a1 = theta0 + (theta1 - theta0) * (i + 1) / angular_steps
        n0 = (cos(a0), sin(a0), 0.0)
        n1 = (cos(a1), sin(a1), 0.0)
        p00 = (center_x + radius * cos(a0), center_y + radius * sin(a0), z0)
        p01 = (center_x + radius * cos(a1), center_y + radius * sin(a1), z0)
        p10 = (center_x + radius * cos(a0), center_y + radius * sin(a0), z1)
        p11 = (center_x + radius * cos(a1), center_y + radius * sin(a1), z1)
        mesh.quad(p00, p10, p11, p01, n0, n0, n1, n1, material, group)


def add_cylinder_patch_y(mesh: Mesh, center_z: float, y0: float, y1: float, radius: float,
                         theta0: float, theta1: float, material: str, group: str,
                         angular_steps=2):
    for i in range(angular_steps):
        a0 = theta0 + (theta1 - theta0) * i / angular_steps
        a1 = theta0 + (theta1 - theta0) * (i + 1) / angular_steps
        n0 = (cos(a0), 0.0, sin(a0))
        n1 = (cos(a1), 0.0, sin(a1))
        p00 = (radius * cos(a0), y0, center_z + radius * sin(a0))
        p01 = (radius * cos(a1), y0, center_z + radius * sin(a1))
        p10 = (radius * cos(a0), y1, center_z + radius * sin(a0))
        p11 = (radius * cos(a1), y1, center_z + radius * sin(a1))
        mesh.quad(p00, p10, p11, p01, n0, n0, n1, n1, material, group)


def add_box(mesh: Mesh, center, half, material: str, group: str):
    x, y, z = center
    hx, hy, hz = half
    p = [
        (x - hx, y - hy, z - hz), (x + hx, y - hy, z - hz),
        (x + hx, y + hy, z - hz), (x - hx, y + hy, z - hz),
        (x - hx, y - hy, z + hz), (x + hx, y - hy, z + hz),
        (x + hx, y + hy, z + hz), (x - hx, y + hy, z + hz),
    ]
    faces = [
        (0, 1, 2, 3, (0, 0, -1)), (7, 6, 5, 4, (0, 0, 1)),
        (0, 4, 5, 1, (0, -1, 0)), (3, 2, 6, 7, (0, 1, 0)),
        (0, 3, 7, 4, (-1, 0, 0)), (1, 5, 6, 2, (1, 0, 0)),
    ]
    for a, b, c, d, n in faces:
        mesh.quad(p[a], p[b], p[c], p[d], n, n, n, n, material, group)


def add_extruded_xy(mesh: Mesh, points, z0: float, z1: float, material: str, group: str,
                    mirror_x: bool = False):
    pts = [((-x if mirror_x else x), y) for x, y in points]
    front = [(x, y, z0) for x, y in pts]
    back = [(x, y, z1) for x, y in pts]
    for i in range(1, len(pts) - 1):
        mesh.triangle(front[0], front[i], front[i + 1],
                      (0, 0, -1), (0, 0, -1), (0, 0, -1), material, group)
        mesh.triangle(back[0], back[i + 1], back[i],
                      (0, 0, 1), (0, 0, 1), (0, 0, 1), material, group)
    for i in range(len(pts)):
        j = (i + 1) % len(pts)
        edge = sub(back[i], front[i])
        normal = unit(cross(edge, sub(front[j], front[i])))
        mesh.quad(front[i], front[j], back[j], back[i], normal, normal, normal, normal, material, group)


def add_extruded_yz(mesh: Mesh, points, x0: float, x1: float, material: str, group: str):
    left = [(x0, y, z) for z, y in points]
    right = [(x1, y, z) for z, y in points]
    for i in range(1, len(points) - 1):
        mesh.triangle(left[0], left[i + 1], left[i],
                      (-1, 0, 0), (-1, 0, 0), (-1, 0, 0), material, group)
        mesh.triangle(right[0], right[i], right[i + 1],
                      (1, 0, 0), (1, 0, 0), (1, 0, 0), material, group)
    for i in range(len(points)):
        j = (i + 1) % len(points)
        edge = sub(right[i], left[i])
        normal = unit(cross(edge, sub(left[j], left[i])))
        mesh.quad(left[i], left[j], right[j], right[i], normal, normal, normal, normal, material, group)


def panel(mesh, corners, normal, material, group):
    """Flat paint, flush glass and lamp faces don't need back-side triangles."""
    mesh.quad(*corners, normal, normal, normal, normal, material, group)


def aft_panel(mesh, center, size, material, group):
    x, y, z = center
    w, h = size[0] / 2, size[1] / 2
    panel(mesh, [(x - w, y - h, z), (x + w, y - h, z),
                 (x + w, y + h, z), (x - w, y + h, z)], (0, 0, -1), material, group)


def conduit(mesh, start, end, across, normal, group):
    """A flush cable tray. Its UV follows the supply line, with no corner stretch."""
    half = mul(across, .5)
    length = dot(sub(end, start), sub(end, start))**.5
    repeats = length / dot(across, across)**.5
    mesh.quad(sub(start, half), sub(end, half), add(end, half), add(start, half),
              normal, normal, normal, normal, 'conduit_rack', group,
              ((0, 0), (repeats, 0), (repeats, 1), (0, 1)))


# A vector stencil around the saucer, legible from the bow. The two scales
# share the same skeleton; coordinates are in a 4 x 6 drafting grid.
STENCIL = {
    "N": ["00 06", "40 46"],
    "C": ["45 36 16 05 01 10 30 41"],
    "-": ["03 43"],
    "1": ["26 20", "00 40"],
    "7": ["06 46 10"],
    "0": ["10 01 05 16 36 45 41 30 10"],
    "U": ["06 01 10 30 41 46"],
    "S": ["45 36 16 05 04 13 33 42 41 30 10 01"],
    "E": ["46 06 00 40", "03 33"],
    "T": ["06 46", "26 20"],
    "R": ["00 06 36 45 44 33 03", "23 40"],
    "P": ["00 06 36 45 44 33 03"],
    "I": ["06 46", "26 20", "00 40"],
}


REGISTRIES = (("NCC-1701", .251, .0054, .0044), ("USS ENTERPRISE", .200, .00300, .0026))


def saucer_registry(mesh, text, radius, step, ink_width):
    # The lettering is real dress geometry, not screen text. Bend each stroke to the
    # deck and project onto its own sloping annulus for correct grazing-angle parallax.
    def paint(corners):
        # A chord bridging the two deck slopes dips through the skin at the
        # crest. Split the stencil in drafting space, with shared edge points.
        crest = radius - .235
        if min(y for x, y in corners) < crest < max(y for x, y in corners):
            inner, outer = [], []
            for (x, y), (u, v) in zip(corners, corners[1:] + corners[:1]):
                if y >= crest:
                    inner.append((x, y))
                if y <= crest:
                    outer.append((x, y))
                if min(y, v) < crest < max(y, v):
                    split = (x + (u - x) * (crest - y) / (v - y), crest)
                    inner.append(split)
                    outer.append(split)
            paint(inner)
            paint(outer)
            return
        points, normals = [], []
        slope = .007 / .085 if min(y for x, y in corners) >= crest else .010 / .065
        for x, y in corners:
            a = x / radius
            r = radius - y
            height = .100 - (r - .235) * slope
            points.append((r * sin(a), height + .00014, .228 + r * cos(a)))
            normals.append((sin(a) * slope, 1, cos(a) * slope))
        for i in range(1, len(points) - 1):
            mesh.triangle(points[0], points[i], points[i+1], normals[0], normals[i], normals[i+1],
                          "registry_ink", "registry")

    for i, char in enumerate(text):
        center = (i - (len(text) - 1) / 2) * 6 * step
        # Square cuts at the steep joins of N and 1 avoid needle-like miters.
        if char in ("N", "1"):
            h = ink_width / 2
            x0, x1 = center - 2*step, center + 2*step
            if char == "N":
                cuts = [(x0-h, 3*step), (x0+h, 3*step), (x1+h, -3*step), (x1-h, -3*step)]
            else:
                cuts = [(x0, step), (x0 + 1.4*h, step - 1.4*h), (center+h, 3*step), (center-h, 3*step)]
            paint(cuts)
        for stroke in STENCIL.get(char, ()):
            points = [(center + (int(x) - 2) * step, (int(y) - 3) * step) for x, y in stroke.split()]
            # Meet exactly at the miter. Extending a short bevel past its
            # neighbour produces conspicuous spikes on the small nameplate.
            def join(index, tangent, end):
                x, y = points[index]
                h = ink_width / 2
                neighbor = index + end
                if points[0] == points[-1]:
                    neighbor %= len(points) - 1
                shift = 0
                if 0 <= neighbor < len(points):
                    px, py = points[neighbor]
                    tx, ty = unit(((px-x)*end, (py-y)*end))
                    a, b = tangent
                    turn = a*ty - b*tx
                    shift = max(-1.7, min(1.7, turn / max(.01, 1+a*tx+b*ty)))
                return shift * h

            for j, ((x, y), (u, v)) in enumerate(zip(points, points[1:])):
                dx, dy = unit((u-x, v-y))
                a = join(j, (dx, dy), -1)
                b = join(j+1, (dx, dy), 1)
                h = ink_width / 2
                paint([(px+dx*t-dy*w, py+dy*t+dx*w) for px, py, t, w in
                       ((x, y, -a, h), (x, y, a, -h), (u, v, b, -h), (u, v, -b, h))])


def revolved_sector(mesh, point, profile, a, b, steps, materials, group):
    """Closed wedge. The profile runs clockwise from the inner top edge."""
    rings = [[point(r, h, a+(b-a)*i/steps) for r, h in profile] for i in range(steps+1)]
    for step, (left, right) in enumerate(zip(rings, rings[1:])):
        angle = a+(b-a)*(step+.5)/steps
        for j, material in enumerate(materials):
            k = (j+1) % len(profile)
            r, h = profile[j]
            s, y = profile[k]
            mid = (r+s)/2, (h+y)/2
            normal = sub(point(mid[0]+h-y, mid[1]+s-r, angle), point(*mid, angle))
            panel(mesh, (left[j], left[k], right[k], right[j]), normal, material, group)
    for ring, angle, direction in ((rings[0], a, -1), (rings[-1], b, 1)):
        tangent = sub(point(1, 0, angle+direction*.001), point(1, 0, angle))
        for j in range(1, len(ring)-1):
            mesh.triangle(ring[0], ring[j], ring[j+1], tangent, tangent, tangent, materials[-1], group)


def cabin_finish(glass, wide=False):
    name = ("gallery_" if wide else "cabin_") + glass
    MATERIALS[name] = MATERIALS[glass]
    return name


def cabin_pane(mesh, corners, normal, glass, group, wide=False):
    corners = list(corners)
    if dot(sub(corners[1], corners[0]), cross((0, 1, 0), normal)) < 0:
        corners = corners[1], corners[0], corners[3], corners[2]
    mesh.quad(*corners, normal, normal, normal, normal, cabin_finish(glass, wide), group,
              ((0, 0), (1, 0), (1, 1), (0, 1)))


def gallery_window(mesh, origin, facing, width, height, depth, glass, group):
    """A splayed pressure frame with a recessed inner wall and a narrow ceiling light."""
    across = cross((0, 1, 0), facing)

    def p(x, y, d):
        return add(add(origin, mul(across, x)), add((0, y, 0), mul(facing, d)))

    def outline(w, h, d):
        cut = min(w, h)*.32
        return [p(x, y, d) for x, y in ((-w+cut,-h),(w-cut,-h),(w,-h+cut),(w,h-cut),
                                         (w-cut,h),(-w+cut,h),(-w,h-cut),(-w,-h+cut))]

    w, h = width/2, height/2
    outer = outline(w+h*.41, h*1.41, -depth*.34)
    rim = outline(w+h*.20, h*1.20, depth)
    throat = outline(w, h, depth*.87)
    back = outline(w*.94, h*.94, 0)
    for outside, inside, material in ((outer, rim, 'hull_silver'), (rim, throat, 'trim_sill'),
                                      (throat, back, 'trim_titanium')):
        for i in range(8):
            k = (i+1)%8
            normal = cross(sub(outside[k], outside[i]), sub(inside[i], outside[i]))
            panel(mesh, (outside[i], outside[k], inside[k], inside[i]), normal, material, group+'_frames')
    # Preserve a complete aperture UV under the bevel and across the fan diagonal.
    uv = [(.5 + dot(sub(corner, origin), across) / (.94*width),
           .5 + (corner[1] - origin[1]) / (.94*height)) for corner in back]
    for i in range(1, 7):
        mesh.triangle(back[0], back[i], back[i+1], facing, facing, facing, cabin_finish(glass),
                      group+'_windows', (uv[0], uv[i], uv[i+1]))
    if glass != 'trim_glass':
        panel(mesh, [p(x*w,y*h,depth*.12) for x,y in ((-.85,.52),(.85,.52),(.85,.72),(-.85,.72))],
              facing, 'window_linen' if glass == 'window_warm' else 'window_dusk', group+'_soffit')
    if width > 1.8*height:
        girder(mesh, p(0,-h,depth*.55), p(0,h,depth*.55), h*.16, 'trim_sill', group+'_mullion')


def bridge(mesh):
    z = .218
    # The pressure skin sits behind the glazing. Three upright decks share two inset belts.
    profile = [(0,.1494),(.010,.1494),(.016,.1487),(.022,.1469),(.026,.1444),(.028,.1422),
               (.0296,.1405),(.0296,.1396),(.028,.1391),(.028,.1335),(.030,.1328),(.034,.1328),
               (.035,.1318),(.043,.1304),(.049,.1286),(.055,.1283),(.0578,.1272),(.0578,.1265),
               (.056,.126),(.056,.1215),(.0577,.1209),(.0577,.1195),(.056,.119),(.056,.1145),
               (.059,.114),(.062,.114),(.070,.1127),(.081,.108),(.081,.102)]
    finishes = ['hull_silver']*5 + ['hull_alloy','trim_pearl','trim_titanium','hull_graphite',
                'trim_sill','hull_plating','trim_titanium','hull_alloy','hull_silver','hull_plating',
                'hull_alloy','trim_pearl','trim_sill','hull_graphite','trim_titanium','hull_satin',
                'trim_titanium','hull_graphite','trim_sill','hull_alloy','hull_plating','hull_satin','hull_light']
    add_lathe_y(mesh, z, profile, finishes, ['bridge']*len(finishes), 144)

    def point(r, h, a):
        return r*cos(a), h, z+r*sin(a)

    for radius, base, count in ((.028,.1363,24), (.056,.1167,48), (.056,.1167+DECK/.80,48)):
        for i in range(count):
            a = (i+.5)*2*pi/count
            if i%6 == 0 or (sin(a) < -.93 and count == 48):
                continue
            glass = ('window_cool','trim_glass','window_warm','window_cool','window_dusk')[(i+int(base*1000))%5]
            gallery_window(mesh, point(radius+.00012,base,a), (cos(a),0,sin(a)),
                           .0048, 1.15/METRES/.8, .00122, glass, 'bridge')
    for i in range(24):
        a = i*pi/12
        # Cantilevered foot plates, with actual returns on the underside and at the ends.
        plate = [(.061,.1144),(.0698,.1133),(.074,.1115),(.074,.110),(.061,.1128)]
        revolved_sector(mesh, point, plate, a+.004, a+pi/12-.004, 5,
                        ['hull_alloy','hull_silver','trim_titanium','hull_mid','hull_satin'], 'bridge_apron')
        if i%3 == 0:
            t = a + pi/48
            pier = [(.055,.1282),(.0577,.1279),(.0588,.1257),(.0597,.1134),(.055,.1134)]
            revolved_sector(mesh, point, pier, t-.044, t+.044, 3,
                            ['hull_silver','hull_alloy','hull_plating','hull_mid','hull_satin'], 'bridge_pier')
        if i%6 == 0:
            for j in range(5):
                t = a+(j-2)*.038
                girder(mesh, point(.036,.1319,t), point(.047,.1296,t), .00082,
                       'trim_titanium', 'bridge_heat_exchange')
    for sign in (-1, 1):
        add_box(mesh, (sign*.071, .11265, z+.012), (.00152,.00114,.0023), 'trim_titanium', 'bridge_nav_base')
        add_box(mesh, (sign*.071, .1140, z+.012), (.00045,.00029,.00058),
                'window_red' if sign < 0 else 'window_green', 'bridge_nav_lamp')
    cap = [(0,.155),(.00072,.155),(.0011,.1544),(.0011,.1526),(.003,.1518),(.003,.1512),
           (.0056,.1512),(.0061,.1507),(.0061,.1501),(.009,.1499),(.0095,.1486)]
    add_lathe_y(mesh, z, cap, ['window_dusk','trim_pearl','trim_sill','hull_alloy','trim_titanium',
                'hull_silver','trim_sill','trim_ink','hull_plating','hull_alloy'], ['bridge_beacon']*10, 48)


def saucer_detail(mesh):
    # Outer skin is broken into large rings and finer, staggered maintenance bays.
    # Protect the entire stroke plus one stroke's clearance beyond each end.
    half_arc = max(((3 * (len(text) - 1) + 2) * step + 1.5 * width) / radius
                   for text, radius, step, width in REGISTRIES)
    for ri, (r0, r1, y0, y1, count) in enumerate([
            (.113, .147, .10876, .10714, 32), (.152, .230, .10684, .10041, 48),
            (.237, .285, .09969, .09231, 56), (.289, .299, .09169, .09015, 64)]):
        for i in range(count):
            a = (i + ri * .5) * (2 * pi / count)
            b = a + 2 * pi / count - .006
            # Test both sides of the wrapped interval. The port plate can start
            # outside the paint strip yet extend across the left stroke of U.
            mid = (a + b) * .5
            if ri in (1, 2) and abs(atan2(sin(mid), cos(mid))) <= half_arc + (b - a) * .5:
                continue
            material = ("hull_alloy", "hull_silver", "hull_plating", "hull_alloy", "hull_silver")[(7*i+ri) % 5]
            corners = [(r * sin(t), y + .00047, .228 + r * cos(t))
                       for r, t, y in ((r0, a, y0), (r1, a, y1), (r1, b, y1), (r0, b, y0))]
            slope = (y0 - y1) / (r1 - r0)
            panel(mesh, corners, (sin(a) * slope, 1, cos(a) * slope), material, "saucer_tiles")

    for inscription in REGISTRIES:
        saucer_registry(mesh, *inscription)
    # Two inhabited decks, with a dark divider between them. Window banks vary
    # in length by compartment; an unlit port is still a physical pane of glass.
    panes = ("window_frost", "window_dusk", "trim_glass", "window_linen",
             "window_cool", "window_dusk", "trim_ink", "window_frost", "window_cabin")
    for deck, group in enumerate(("saucer_windows_upper", "saucer_windows_lower")):
        height = .0668 - deck * DECK / .80
        for bay in range(48):
            if 33 <= bay <= 38 or (deck and bay % 7 == 1):
                continue  # Impulse deck, storage and lifeboats interrupt the banks.
            for port in range(8):
                pattern = (bay * 23 + deck * 43 + port * 71 + port * bay) % 101
                if port == 4 or pattern < 16 + 8 * deck:
                    continue
                angle = (bay + .096 + .104*port + .042*deck) * pi / 24
                width = .0049 if port != 3 or bay % 3 else .0082
                add_cylinder_patch_y(mesh, .228, height, height + PANE / .80, .34335,
                                     angle - width, angle + width, panes[pattern % len(panes)], group, 1)
                # A chamfered return between each recessed pane and the pressure skin.
                def rim(r, h, t):
                    return r*cos(t),h,.228+r*sin(t)

                contours = []
                for r, w, dy in ((.34335,width,0),(.344,width+.00042,.00018),
                                 (.344,width+.001,.00038),(.34285,width+.00135,.0005)):
                    contours.append([rim(r,h,t) for t,h in ((angle-w,height-dy),(angle+w,height-dy),
                                     (angle+w,height+PANE/.8+dy),(angle-w,height+PANE/.8+dy))])
                for inner, outer, finish in zip(contours,contours[1:],('trim_sill','hull_satin','hull_graphite')):
                    for j in range(4):
                        k = (j+1)%4
                        normal = cross(sub(inner[k],inner[j]),sub(outer[j],inner[j]))
                        panel(mesh,(inner[j],inner[k],outer[k],outer[j]),normal,finish,'rim_reveal')
            # The vertical service breaks only span a fraction of a deck section.
            if not deck and bay % 2 == 1:
                a = bay * pi / 24
                add_cylinder_patch_y(mesh, .228, .058, .0705, .3436, a - .004, a + .004,
                                     "hull_graphite", "rim_frames", 1)
                if bay % 6 == 1:
                    add_cylinder_patch_y(mesh, .228, .0587, .0631, .34385, a-.006, a+.006,
                                         "trim_ink", "rim_airlock", 1)
                    add_cylinder_patch_y(mesh, .228, .0631, .0636, .344, a-.006, a+.006,
                                         "window_amber", "rim_exit", 1)
    # Lens housings on the rolling outer shoulder and the paired registry floods.
    for i in range(12):
        angle = i * pi / 6
        if i == 6:
            continue
        x, z = .322 * sin(angle), .228 + .322 * cos(angle)
        add_box(mesh, (x, .0826, z), (.0017, .0011, .0020), "hull_graphite", "deck_light_sockets")
        add_box(mesh, (x, .08393, z), (.00086, .00026, .00095), "window_frost", "deck_practicals")
    for side in (-1, 1):
        # The low hood masks the rear of each twin flood. Only the two
        # outward lenses are luminous, with a break at the centre post.
        x = side * .093
        hood = [(.381,.1041),(.381,.1049),(.383,.10626),(.385,.10626),(.385,.1041)]
        add_extruded_yz(mesh, hood, x-.0023, x+.0023, "hull_satin", "registry_lamp")
        for shift in (-.001, .001):
            panel(mesh, [(x+shift+u, h, .38507) for u,h in
                         ((-.00082,.10489),(.00082,.10489),(.00082,.10604),(-.00082,.10604))],
                  (0,0,1), "window_linen", "registry_lens")

    for side, material in ((-1, "window_red"), (1, "window_green")):
        add_box(mesh, (side * .343, .065, .228), (.004, .002, .006), "trim_dark", "position_socket")
        add_box(mesh, (side * .348, .065, .228), (.001, .001, .002), material, "position_lamp")

    # Small service hatches, concentric hull seams and a recessed inspection gallery.
    for i in range(48):
        angle = i * pi / 24
        for r0, y, w, material in ((.158, .1069, .0012, "hull_graphite"),
                                   (.296, .0912, .002, "trim_titanium"),
                                   (.307, .08875, .001, "hull_dark")):
            slope = .082 if r0 < .2 else .154 if r0 < .3 else .39
            panel(mesh, [(r * sin(a), y - slope * (r - r0), .228 + r * cos(a))
                         for r, a in ((r0, angle), (r0+w, angle), (r0+w, angle+.129), (r0, angle+.129))],
                  (sin(angle) * slope, 1, cos(angle) * slope), material, "deck_expansion_joint")
        for r0, y0, r1, y1 in ((.134, .0291, .144, .0296), (.266, .0371, .289, .0394)):
            for start in (angle, angle+.023):
                panel(mesh, [(r * sin(a), y, .228+r*cos(a)) for r, y, a in (
                          (r0,y0,start), (r1,y1,start), (r1,y1,start+.008), (r0,y0,start+.008))],
                      (sin(angle)*.09, -1, cos(angle)*.09), "trim_titanium", "ventral_inspection")
    for i in range(32):
        a = i * pi / 16
        for j in range(4):
            b = a + j*.037
            panel(mesh, [(r * sin(t), y, .228+r*cos(t)) for r, y, t in (
                   (.232, .03395, b), (.235, .03425, b), (.235, .03425, b+.016), (.232, .03395, b+.016))],
                  (sin(b)*.1, -1, cos(b)*.1), "window_warm" if (i+j)%5 else "trim_ink", "ventral_gallery")

    bridge(mesh)
    # The stepped ventral sensor sits below the pressure shell on a silver bezel.
    add_lathe_y(mesh, .228, [(.132,.030),(.129,.027),(.107,.0235),(.103,.023),
                (.101,.020),(.087,.0195),(.066,.0145),(.056,.0125),(.050,.012),
                (.049,.008),(.045,.0075),(.044,.0058),(.036,.0052),(.031,.0034),
                (.024,.0015),(.017,-.002),(.010,-.0045),(0,-.0055)],
                ['hull_satin','hull_alloy','hull_silver','trim_dark','hull_mid','hull_satin',
                 'hull_silver','hull_alloy','trim_titanium','window_ice','trim_sill','hull_silver',
                 'trim_glass','deflector_rib','deflector_blue','deflector_spoke','window_frost'],
                ['planetary_sensor'] * 17, 80)
    for i in range(12):
        angle = i*pi/6
        for slot in (-1, 1):
            a = angle + slot * .044
            panel(mesh, [(r * sin(t), y, .228 + r * cos(t)) for r, y, t in (
                (.069, .0146, a-.023), (.081, .0174, a-.023),
                (.081, .0174, a+.023), (.069, .0146, a+.023))],
                (sin(a)*.24, -1, cos(a)*.24), "window_dusk" if i % 3 == 0 else "trim_ink", "ventral_ports")
        # Radial service bays sit flush with the underside of the saucer.
        if i == 6:
            continue
        for slot in (-1, 0, 1):
            a = angle + slot*.029
            panel(mesh, [(r*sin(t), y, .228+r*cos(t)) for r, y, t in (
                (.207, .0325, a-.011), (.225, .0333, a-.011),
                (.225, .0333, a+.011), (.207, .0325, a+.011))],
                (sin(a)*.045, -1, cos(a)*.045), "hull_graphite" if slot else "hull_dark", "ventral_bays")


def bay_outline(t, band=1.0):
    # A high single arch over a nearly flat landing sill. Tuck the haunches
    # below the sliding joint so the door rails stay behind the rim.
    s = sin(t)
    # The flat central sill stays below the deck across the full shuttle beam.
    dy = .02345 * s**1.55 if s >= 0 else -.00915 * (1 - cos(t)**4)**.5
    return .0279 * cos(t) * band, -.074 + (-.006 + dy) * band


def hangar(mesh):
    """Recess the pressure doors behind a rolled, swept flight-deck brow."""
    cy = -.074
    rx, crown, keel = ENGINEERING[0][1:]
    mid = -.071 + ((crown + keel) * .5 - BAY_AXIS) / BAY_Y

    def frame_point(t, ring):
        sweep = max(0, sin(t)) ** 2
        if ring < 3:
            bevel = (0, .0014, .0030)[ring]
            x, y = stern_point(t, rx-bevel, .5*(crown-keel)-bevel)
            depth = -.432 if ring == 0 else -.438 + .004*sweep
            return x/BAY_X, mid + y/BAY_Y, depth
        x, y = bay_outline(t, (1.175, 1.105, 1.038, 1.0, 1.0)[ring-3])
        depth = (-.438, -.439, -.4387, -.437, -.4311)[ring-3]
        return x, y, depth + (.002*sweep if ring < 7 else 0)

    finishes = ('hull_satin', 'hull_alloy', 'hull_silver', 'trim_titanium',
                'trim_sill', 'hull_graphite', 'trim_ink')
    for i in range(96):
        a, b = 2 * pi * i / 96, 2 * pi * (i + 1) / 96
        for ring, material in enumerate(finishes):
            corners = (frame_point(a, ring), frame_point(a, ring+1),
                       frame_point(b, ring+1), frame_point(b, ring))
            normal = cross(sub(corners[1], corners[0]), sub(corners[3], corners[0]))
            panel(mesh, corners, normal, material, 'hangar_coaming')
        if i < 48 and i % 3 == 1:
            strip = [(*bay_outline(t, r), -.4393 + .002*sin(t)**2)
                     for t, r in ((a,1.055),(a,1.085),(b,1.085),(b,1.055))]
            panel(mesh, strip, (0,0,-1), 'window_amber' if i < 8 or i > 39 else 'window_cabin',
                  'bay_guidance')

    # Top, sides and aft bulkhead define the interior, with black reveals for scale.
    add_box(mesh, (0, -.074, -.356), (.029, .018, .002), "bay_panel", "hangar_bulkhead")
    add_box(mesh, (0, -.054, -.393), (.029, .0025, .033), "bay_panel", "hangar_ceiling")
    add_box(mesh, (0, -.091, -.401), (.029, .002, .044), "flight_deck", "flight_deck")
    for sign, leaf in ((1, "door_upper"), (-1, "door_lower")):
        # Four overlapping slats run in separate tracks and stack under the sill.
        for j in range(4):
            y = cy + sign * (.00225 + j * .00450)
            z = -.4304 + j * .0013
            add_box(mesh, (0,y,z), (.0281,.00229,.00031), leaf,leaf)
            aft_panel(mesh,(0,y,z-.00042),(.055,.00370),leaf,leaf)
        add_box(mesh, (sign * .029, cy, -.392), (.002, .018, .034), "bay_panel", "hangar_wall")
        for j in range(4):
            z = -.421 + j * .017
            add_box(mesh, (sign * .026, cy, z), (.0015, .015, .002), "hull_mid", "hangar_girder")
            aft_panel(mesh, (sign * .026, cy, z - .0021), (.00085, .010), "window_cabin", "hangar_wall_light")
        for j in range(7):
            z = -.439 + j * .0115
            panel(mesh, [(sign * x, -.0889, z + dz) for x, dz in
                         ((.020, 0), (.022, 0), (.022, .006), (.020, .006))],
                  (0, 1, 0), "window_amber", "landing_lights")
        # The actuators sit below the haunches, outside the eight door tracks.
        for column in range(4):
            y = cy - .012 + column*.00445
            x = sign * (.0334 - .00033 * (column-1)**2)
            add_box(mesh, (x,y,-.4383), (.00155,.00214,.0009), 'hull_graphite','bay_jamb')
            add_box(mesh, (x,y,-.4393), (.0013,.0018,.0004), 'bay_panel','bay_lock')
            for slot in (-1,0,1):
                add_box(mesh, (x,y+slot*.00091,-.43975), (.00107,.00017,.00012),
                        'trim_sill','bay_lock_vent')
        for j in range(8):
            t = (j+.5)*pi/16
            x, y = bay_outline(t, 1.135)
            aft_panel(mesh, (sign*x,y,-.4396+.002*sin(t)**2), (.00116,.00042),
                      'trim_ink', 'bay_interlock')
        for side in (-1,1):
            x = sign*(.023+side*.0011)
            girder(mesh, (x,-.060,-.424), (x,-.060,-.36), .0008, 'trim_titanium','hangar_conduit')
            for k in range(6):
                z = -.421+k*.011
                girder(mesh, (x,-.060,z), (x,-.056,z), .001, 'hull_alloy','hangar_bracket')
        # Keep the amber marker arrays visible even from a low, near-axial approach.
        aft_panel(mesh, (sign * .021, -.091, -.4452), (.009, .0022), "window_amber", "landing_lights")
        # Fresnel-reflective tracks, edge paint, and tie-down recesses.
        for x, w, material in ((.018, .00048, "trim_stripe"), (.013, .0008, "trim_sill"),
                               (.0142, .00020, "trim_pearl"), (.024, .00032, "trim_ink")):
            panel(mesh, [(sign * (x+dx), -.08895, z) for dx, z in
                         ((-w, -.444), (w, -.444), (w, -.359), (-w, -.359))],
                  (0, 1, 0), material, "deck_tracks")
        for j in range(13):
            z = -.442 + j * .0065
            panel(mesh, [(sign * x, -.08889, z + dz) for x, dz in
                         ((.0145, 0), (.0168, 0), (.0168, .0012), (.0145, .0012))],
                  (0, 1, 0), "trim_dark", "tie_downs")
            aft_panel(mesh, (sign * (.002 + j * .0019), -.0908, -.4453), (.0012, .00175),
                      "trim_ink" if j % 2 else "trim_titanium", "deck_grille")
        for j in range(7):
            z = -.421 + j * .009
            add_box(mesh, (sign * .0236, -.085, z), (.0008, .0024, .0032),
                    "trim_titanium", "service_duct")
        x = sign * .02271
        conduit(mesh,(x,-.085,-.424),(x,-.085,-.364),(0,.0043,0),(-sign,0,0),'deck_supply')
        for j in range(3):
            x = sign * (.010 + j * .0047)
            aft_panel(mesh,(x,-.077,-.3582),(.0043,.0046),'thermal_quilt','airlock_insulation')
    # Recessed inner airlock and a row of small illuminated workstations.
    for sign in (-1, 1):
        # Human-scale doors under the control gallery, with a lit header and handrails.
        for i in range(3):
            x = sign * (.006 + .0063*i)
            aft_panel(mesh, (x, -.0874, -.3585), (1.8/(METRES*BAY_X), 2.25/(METRES*BAY_Y)), "trim_ink", "airlock")
            aft_panel(mesh, (x, -.0856, -.3587), (.0019, .00032), "window_ice", "airlock_header")
        for level in range(1, 4):
            y = -.089 + level*DECK/BAY_Y
            add_box(mesh, (sign*.0219, y, -.391), (.0022, .00024, .032), "hull_satin", "service_gallery")
            for dy in (.00092, .00168):
                add_box(mesh, (sign*.0198, y+dy, -.391), (.00012, .00012, .032), "trim_brass", "gallery_rail")
            for i in range(12):
                z = -.422 + i*.0055
                add_box(mesh, (sign*.0198, y+.00087, z), (.00013,.00087,.00013), "trim_pearl", "gallery_post")
                if i % 3 != 1:
                    add_box(mesh, (sign*.0237, y+.0023, z), (.0002, PANE/(2*BAY_Y), .0016),
                            "window_dusk" if (i+level)%3 else "window_linen", "gallery_glass")
        for i in range(4):
            z = -.420 + i*.017
            add_box(mesh, (sign*.0241, -.070, z), (.0005, .010, .0007), "trim_titanium", "hangar_column")
            add_box(mesh, (sign*.0244, -.080, z+.008), (.0012, .0018, .0056), "trim_titanium", "workstation")
            aft_panel(mesh, (sign*.0244, -.079, z+.0023), (.0017, .0005), "window_dusk", "console")
    for y in (-.069, -.065):
        aft_panel(mesh, (0, y, -.3581), (.035, .0008), "window_cabin", "dock_control")
    for z in (-.419, -.402, -.385, -.368):
        add_box(mesh, (0, -.057, z), (.021, .0015, .0025), "trim_pearl", "hangar_lintel")
        aft_panel(mesh, (0, -.057, z - .0026), (.028, .00085), "window_frost", "ceiling_strip")
    aft_panel(mesh, (0, -.0518, -.4388), (.0036, .00084), "window_green", "hangar_beacon")


# Hull stations are in the final ship frame. Keep the full-depth pressure vessel
# under the neck, with separate crown and keel lines through the flight deck.
BAY_Z = -.182
BAY_AXIS = -.051
ENGINEERING = [
    # z, half beam, crown, keel
    (BAY_Z, .0515, -.0215, -.085), (-.169, .0535, -.018, -.085),
    (-.143, .0555, -.015, -.085), (-.100, .055, -.014, -.0855),
    (-.060, .0535, -.013, -.087), (-.025, .051, -.0135, -.090),
    (.006, .0495, -.015, -.095), (.036, .0495, -.0185, -.102),
    (.064, .050, -.022, -.111), (.092, .0505, -.024, -.118),
    (.121, .0505, -.025, -.1218), (.149, .050, -.026, -.12235),
    (.172, .049, -.027, -.1215), (.192, .0475, -.029, -.119),
    (.210, .044, -.032, -.115), (.222, .038, -.038, -.109),
    (.228, .030, -.046, -.101), (.231, .023, -.052, -.095)]


def section_at(rows, position):
    for a, b in zip(rows, rows[1:]):
        if position <= b[0]:
            t = (position - a[0]) / (b[0] - a[0])
            return tuple(x + t*(y-x) for x, y in zip(a[1:], b[1:]))
    raise ValueError(f'Section outside hull at {position}')


def stern_point(a, radius, height):
    # A broad, arched brow with shoulders over the interlocks and a flatter sill.
    s = sin(a)
    return radius*cos(a)*(1.0 - .10*s + .24*s*s), height*s


def engineering_skin(z, a, inset=0):
    rx, top, bottom = section_at(ENGINEERING, z)
    x, y = stern_point(a, rx, (top-bottom)*.5)
    roundness = smooth(-.14, .06, z)
    x += (rx*cos(a)-x)*roundness
    return x + inset*cos(a), (top+bottom)*.5 + y + inset*sin(a), z


def keel_service(mesh):
    # Two matching banks of conformal cooling panels straddle the keel.
    # Each cover is bounded by the same stations as its pressure shell.
    for side in (-1, 1):
        def skin(z, angle, lift):
            return engineering_skin(z, -pi/2 + side*angle, lift/METRES)

        def strip(z0, z1, a0, a1, h0, h1, material, group):
            mid = (a0+a1)/2
            points = (skin(z0,a0,h0),skin(z0,a1,h1),skin(z1,a1,h1),skin(z1,a0,h0))
            panel(mesh, points, (side*sin(mid),-cos(mid),0), material, group)

        for start, end in zip(ENGINEERING[6:14], ENGINEERING[7:15]):
            z0, z1 = start[0], end[0]
            for a0,a1,h0,h1,finish in ((.255,.278,-.07,.26,'trim_titanium'),
                                        (.278,.319,.26,.27,'hull_satin'),
                                        (.319,.329,.27,.11,'trim_sill'),
                                        (.329,.388,.11,.11,'trim_ink'),
                                        (.388,.404,.11,.26,'trim_sill'),
                                        (.404,.462,.26,.26,'hull_alloy'),
                                        (.462,.49,.26,-.07,'hull_satin')):
                strip(z0,z1,a0,a1,h0,h1,finish,'keel_fairing')
            # Eight louvres per bay, sloped forward to catch grazing light.
            pitch = (z1-z0)/8
            for j in range(8):
                z = z0 + j*pitch
                corners = (skin(z,.331,.12),skin(z,.386,.12),
                           skin(z+.73*pitch,.386,.29),skin(z+.73*pitch,.331,.29))
                panel(mesh, corners, (side*.35,-.94,-.14), 'hull_graphite', 'keel_louvres')
        for z, direction in ((ENGINEERING[6][0],-1),(ENGINEERING[14][0],1)):
            for a0,a1 in ((.278,.319),(.319,.388),(.388,.462)):
                panel(mesh, (skin(z,a0,.27),skin(z,a1,.27),skin(z,a1,-.08),skin(z,a0,-.08)),
                      (0,0,direction), 'trim_sill','keel_endplate')


def engineering(mesh):
    rings = []
    for z, *_ in ENGINEERING:
        rings.append([engineering_skin(z, j*pi/48) for j in range(96)])

    def normal(i, j):
        tangent = sub(rings[i][(j+1) % 96], rings[i][j-1])
        axis = sub(rings[min(i+1, len(rings)-1)][j], rings[max(i-1, 0)][j])
        return unit(cross(tangent, axis))

    for i, (start, end) in enumerate(zip(rings, rings[1:])):
        for j in range(96):
            k = (j+1) % 96
            material = 'hull_silver' if i < 14 else 'hull_alloy'
            if i == 0:
                material = 'hull_satin'
            elif 58 <= j < 86 and i > 6:
                material = 'hull_plating'
            mesh.quad(start[j], start[k], end[k], end[j], normal(i,j), normal(i,k),
                      normal(i+1,k), normal(i+1,j), material, 'engineering_hull')

    # Raised service trunk between the wing roots. Its width grows into the dorsal.
    for start, end in zip(ENGINEERING, ENGINEERING[1:]):
        if start[0] >= .036:
            break
        def trunk(z, band):
            width = (.034, .052, .105, .175)[abs(band)] * (.45 + .55*smooth(BAY_Z,.0,z))
            angle = pi/2 + (width if band > 0 else -width if band < 0 else 0)
            lift = (.0019,.0022,.0018,.0001)[abs(band)] * smooth(BAY_Z,-.143,z)
            return engineering_skin(z,angle,lift)
        for band in range(-3,3):
            material = ('trim_sill','trim_titanium','hull_alloy')[min(abs(band),abs(band+1))]
            panel(mesh, [trunk(z,j) for z,j in ((start[0],band),(end[0],band),
                                                 (end[0],band+1),(start[0],band+1))],
                  (0,1,0), material, 'dorsal_trunk')

    for sign in (-1, 1):
        def patch(z0, z1, y0, y1, offset, material, group, rise=0):
            points = []
            for z, y in ((z0,y0),(z1,y0+rise),(z1,y1+rise),(z0,y1)):
                _, top, bottom = section_at(ENGINEERING,z)
                angle = asin((2*y-top-bottom)/(top-bottom))
                points.append(engineering_skin(z, angle if sign > 0 else pi-angle, offset))
            panel(mesh, points, (sign,0,0), material, group)

        # The thin red pennant follows the pressure shell, below the pylon fairing.
        for i in range(72):
            z = -.035 + .00325*i
            y = -.071 + max(0, .049-z)*.13
            rise = -.071 + max(0, .049-z-.00325)*.13 - y
            patch(z, z+.00325, y, y+.00120, .00016, 'trim_carmine', 'engineering_pennant', rise)
            if i > 17:
                patch(z, z+.00325, y+.00150, y+.00184, .00018, 'trim_brass', 'engineering_pennant', rise)
        for row, (z0, count, y) in enumerate([(.043,27,-.055), (.078,21,-.064),
                                              (.044,26,-.089), (-.16,23,-.063)]):
            for j in range(count):
                if j % 7 in (4,5) or j % 10 == 6:
                    continue
                z = z0 + .006*j
                glass = ('window_dusk', 'window_cabin', 'trim_glass', 'window_frost')[(j+row)%4]
                # The glass, inner gasket and bevel follow the actual axial and
                # transverse curvature, including the taper ahead of the airlocks.
                def frame(allowance, lift):
                    d = allowance/METRES
                    corners = []
                    for depth, height in ((z-d,y-d),(z+.0034+d,y-d),
                                          (z+.0034+d,y+1.03/METRES+d),(z-d,y+1.03/METRES+d)):
                        _, top, bottom = section_at(ENGINEERING,depth)
                        a = asin((2*height-top-bottom)/(top-bottom))
                        corners.append(engineering_skin(depth, a if sign > 0 else pi-a, lift/METRES))
                    return corners
                outer, lip, pane = frame(.26,-.04), frame(.12,.23), frame(0,.075)
                for j0 in range(4):
                    j1 = (j0+1)%4
                    for front, back, finish in ((outer,lip,'hull_alloy'),(lip,pane,'trim_sill')):
                        corners = (front[j0],front[j1],back[j1],back[j0])
                        n = unit(cross(sub(corners[1],corners[0]),sub(corners[3],corners[0])))
                        panel(mesh, corners, mul(n,sign if n[0]>0 else -sign), finish, 'secondary_reveals')
                cabin_pane(mesh, pane, (sign,0,0), glass, 'secondary_windows')
        for z, y in ((.095,-.076),(.185,-.077),(.137,-.048)):
            for radius, offset, mat in ((.0046,.00027,'trim_titanium'),(.0034,.00047,'trim_ink'),(.0023,.00058,'trim_glass')):
                def port(angle):
                    depth = z + radius*cos(angle)
                    _, top, bottom = section_at(ENGINEERING, depth)
                    a = asin((2*(y+radius*sin(angle))-top-bottom)/(top-bottom))
                    return engineering_skin(depth, a if sign > 0 else pi-a, offset)
                center = mul(add(port(0),port(pi)), .5)
                n = (sign,0,0)
                for j in range(16):
                    mesh.triangle(center, port(j*pi/8), port((j+1)*pi/8), n,n,n,mat,'engineering_airlock')


# Height, aft edge, leading edge, half beam. The foot flares aft into the spine.
DORSAL = [(-.048,-.072,.156,.034),(-.030,-.045,.162,.031),
          (-.018,-.011,.174,.026),(-.009,.016,.183,.022),
          (.000,.039,.194,.0195),(.010,.060,.207,.0185),
          (.017,.070,.217,.019),(.023,.072,.229,.022),
          (.029,.066,.245,.028),(.040,.056,.260,.034)]


def shell_normals(sections, direction):
    # Average tangents across section boundaries, including both leading edges.
    result = []
    for i, ring in enumerate(sections):
        before = sections[max(0, i-1)]
        after = sections[min(i+1, len(sections)-1)]
        normals = []
        for j, p in enumerate(ring):
            tangent = add(unit(sub(ring[(j+1) % len(ring)], p)), unit(sub(p, ring[j-1])))
            axis = sub(after[j], before[j])
            normals.append(unit(mul(cross(tangent, axis), direction)))
        result.append(normals)
    return result


def neck(mesh):
    # Rounded entry and trailing edge. The middle chord stays flat for the deck lights.
    edges = [(0,0),(.009,.39),(.039,.72),(.10,.93),(.19,1),(.76,1),
             (.88,.95),(.95,.77),(.986,.44),(1,0)]
    for sign in (-1,1):
        def skin(y, t, width=1):
            aft, fore, beam = section_at(DORSAL,y)
            return sign*width*beam, y, aft+t*(fore-aft)

        contour = edges + [(t,-w) for t,w in edges[-2:0:-1]]
        rings = [[skin(y,t,w) for t,w in contour] for y, *_ in DORSAL]
        normals = shell_normals(rings, -sign)
        for i, (a,b) in enumerate(zip(rings, rings[1:])):
            for j in range(len(edges)-1):
                mat = 'hull_silver' if j < 6 else 'hull_alloy'
                if j == 0 or (j == 7 and i < 7):
                    mat = 'hull_satin'
                mesh.quad(a[j], b[j], b[j+1], a[j+1], normals[i][j], normals[i+1][j],
                          normals[i+1][j+1], normals[i][j+1], mat, 'neck')
        for row in range(7):
            y = -.018 + row*DECK
            for j in range(13):
                if (j+2*row)%6 in (0,5):
                    continue
                t = .213 + j*.041
                material = ('window_linen','trim_glass','window_dusk','window_frost')[(j+row)%4]
                panel(mesh,[skin(y+dy,t+dt,1.008) for dt,dy in
                            ((0,0),(.022,0),(.022,.00176),(0,.00176))],
                      (sign,0,0),material,'neck_windows')


def deflector(mesh):
    # Roll the engineering shell into a split retaining lip. The bowl and
    # floating feed sit aft of the lip, including when viewed in profile.
    axis = -.0735
    profile = [(.211,.037),(.220,.035),(.227,.032),(.230,.031),
               (.232,.031),(.233,.032),(.236,.032),(.239,.0355),
               (.244,.0375),(.247,.038),(.249,.0376),(.250,.036),
               (.250,.0348),(.249,.0342),(.247,.0335),(.246,.0325),
               (.245,.0315),(.241,.027),(.237,.019),(.236,.016),
               (.2365,.014),(.237,.012),(.238,.010),(.241,.008),
               (.242,.006),(.2425,.003),(.2426,0)]
    materials = ['hull_silver','hull_satin','trim_titanium','trim_ink',
                 'trim_titanium','hull_graphite','hull_satin','hull_alloy',
                 'hull_silver','hull_silver','trim_titanium','trim_sill',
                 'trim_ink','trim_titanium','trim_glass','deflector_rib',
                 'deflector_blue','deflector_blue','trim_titanium','deflector_spoke',
                 'trim_sill','trim_titanium','deflector_blue','deflector_blue',
                 'deflector_spoke','deflector_spoke']
    add_lathe_z(mesh, 0, axis, profile, materials, ['deflector']*len(materials),
                120, open_stern=True, smooth_profile=True)

    def polar(radius, z, a):
        return radius*cos(a), axis + radius*sin(a), z

    def blade(r0, r1, z0, z1, width, material, group):
        corners = [polar(r,z,t) for r,z,t in ((r0,z0,a-width),(r1,z1,a-width),
                                              (r1,z1,a+width),(r0,z0,a+width))]
        slope = (z0-z1)/(r1-r0)
        panel(mesh, corners, (slope*cos(a),slope*sin(a),1), material, group)

    for i in range(40):
        a = i*pi/20
        blade(.019,.027,.23719,.24119,.019,'trim_titanium','deflector_vanes')
        blade(.027,.0315,.24119,.24519,.014,'trim_sill','deflector_slots')
        blade(.0335,.0342,.24715,.24915,.026,'trim_ink','deflector_slots')
        if i % 4 == 0:
            # Ten cleats spanning the break between the shell and the rim.
            revolved_sector(mesh, polar, [(.0305,.228),(.0325,.228),(.0362,.2395),
                            (.0373,.243),(.035,.243)], a-.042,a+.042,3,
                            ['trim_sill','hull_alloy','trim_titanium','trim_dark','trim_sill'],
                            'deflector_cleats')
    for radius, depth in ((.011,.23788),(.0188,.23735),(.027,.24148),(.0325,.24658)):
        profile = [(depth-.00084,radius+.00033),(depth,radius+.0002),
                   (depth,radius-.00018),(depth-.00084,radius-.00028)]
        add_lathe_z(mesh,0,axis,profile,['trim_dark','trim_titanium','trim_sill'],
                    ['deflector_rings']*3,120,open_stern=True,open_bow=True)


def pylon(mesh, sign, side):
    # Split saddle at the load-bearing foot of the wing. Follow the rear taper.
    for j in range(20):
        t0, t1 = j/20, (j+1)/20
        def saddle(t, band):
            z = -.161 + .167*t
            spread = (.24 + .76*sin(pi*t)**.62)
            angle = .53 + spread * (-.29, -.235, .28, .36)[band]
            lift = (.0002,.0022,.0028,.0002)[band] * spread
            return engineering_skin(z, angle if sign > 0 else pi-angle, lift)
        for band, finish in enumerate(('trim_titanium','hull_graphite','hull_alloy')):
            panel(mesh,[saddle(t0,band),saddle(t1,band),saddle(t1,band+1),saddle(t0,band+1)],
                  (sign,.59,0), finish, 'pylon_saddle')
    # Loft an airfoil over the curved span. Both ends penetrate their mating
    # shells: a mounting pad no longer hangs loose above the secondary hull.
    stations = [(.027,-.052,-.079,.076,.015),(.044,-.039,-.076,.068,.013),
                (.058,-.023,-.071,.055,.010),(.076,-.002,-.062,.042,.008),
                (.094,.019,-.057,.034,.007),(.106,.036,-.054,.033,.007),
                (.113,.052,-.056,.038,.009),(.116,.073,-.060,.044,.013)]
    sections = []
    for x, y, z, chord, thickness in stations:
        sections.append([(sign*(x - .62*t*thickness), y + .78*t*thickness, z + w*chord)
                         for w, t in ((-1, 0), (-.91, -.38), (-.60, -.82), (.41, -1),
                                      (.84, -.76), (1, 0), (.84, .76), (.41, 1),
                                      (-.60, .82), (-.91, .38))])
    normals = shell_normals(sections, -sign)
    for i, (start, end) in enumerate(zip(sections, sections[1:])):
        # Tie each load path back into the root and the engine mount.
        for edge in (2, 8):
            girder(mesh,start[edge],end[edge],.0026,'trim_titanium','pylon_longeron')
        if i in (1, 4, 6):
            for edge in range(len(start)):
                girder(mesh,start[edge],start[(edge+1)%len(start)],.0034,'hull_alloy','pylon_collar')
        for j in range(len(start)):
            k = (j + 1) % len(start)
            material = "hull_satin"
            if j in (2, 3, 4, 5, 6, 7):
                material = "hull_silver"
            elif j in (0, 9) or i == 6:
                material = "hull_graphite"
            mesh.quad(start[j], end[j], end[k], start[k], normals[i][j], normals[i+1][j],
                      normals[i+1][k], normals[i][k], material, 'pylon_' + side)


# Sections run aft to forward in the final hull frame. The rear aperture is
# oblique, the forward lip leans over the collector, and the keel stays full
# where it meets the pylon. Each station gives z, y, two radii and lip rake.
ENGINE_X = .116
ENGINE_SECTIONS = [
    (-.550, .054, .0190, .0135, -.009), (-.526, .055, .0225, .0190, -.006),
    (-.471, .059, .0255, .0240, -.002), (-.402, .065, .0285, .0285, 0),
    (-.331, .071, .0310, .0305, 0), (-.260, .077, .0320, .0325, 0),
    (-.185, .082, .0335, .0350, 0), (-.119, .087, .0355, .0390, 0),
    (-.075, .091, .0385, .0420, 0), (-.046, .095, .0405, .04252, .005),
    (-.021, .097, .0400, .04055, .011), (-.005, .098, .0370, .0365, .016),
    ( .002, .098, .0335, .0335, .016)]


def engine_skin(cx, z, a, lift=0):
    for left, right in zip(ENGINE_SECTIONS, ENGINE_SECTIONS[1:]):
        if z <= right[0]:
            break
    u = (z-left[0]) / (right[0]-left[0])
    y, x_radius, y_radius, rake = (l+(r-l)*u for l, r in zip(left[1:], right[1:]))
    return cx+(x_radius+lift)*cos(a), y+(y_radius+lift)*sin(a), z+rake*sin(a)


def engine_strip(mesh, cx, rows, material, group, steps=4, *, inside=False):
    # Use the same loft for raised panels, paint and channel lining. The
    # derivatives include the centreline slope and changing lip angle.
    previous = None
    for z, lo, hi, lift in rows:
        row = []
        for k in range(steps+1):
            a = lo + (hi-lo)*k/steps
            point = engine_skin(cx,z,a,lift)
            tangent = sub(engine_skin(cx,z,a+.001,lift),engine_skin(cx,z,a-.001,lift))
            axis = sub(engine_skin(cx,z+.0001,a,lift),engine_skin(cx,z-.0001,a,lift))
            normal = unit(cross(tangent,axis))
            # Ten lengths around the barrel close both ends of a mirrored
            # mip chain. Hold the joint locations through the lip's rake.
            uv = (z*METRES/14 + .07, 5*a/pi + .21)
            row.append((point, mul(normal,-1) if inside else normal, uv))
        if previous:
            for i in range(steps):
                corners = previous[i], previous[i+1], row[i+1], row[i]
                points, normals, uvs = zip(*corners)
                mesh.quad(*points,*normals,material,group,uvs if group in PANEL_GROUPS else None)
        previous = row


def collector(mesh, cx, side):
    # A cold convex field behind the turbine and stationary meridian spine.
    # A rounded lens sits inside a pair of concentric gasket and clamp rings.
    dome = [(.0355*sin(i*pi/36), .032*cos(i*pi/36)) for i in range(18)]
    profile = [(-.017,.032), *dome, (.0355,0)]
    add_lathe_z(mesh,cx,.098,profile,['trim_titanium']+['collector_blue']*18,
                ['collector_'+side]*19,128,open_stern=True,smooth_profile=True)
    seal = [(-.016,.0321),(.003,.0328),(.0042,.0327),(.005,.03225),(.005,.03155),(.004,.0313)]
    add_lathe_z(mesh,cx,.098,seal,['trim_sill','trim_titanium','trim_pearl','trim_dark','trim_sill'],
                ['collector_seal']*5,96,open_stern=True,open_bow=True)
    def point(r, z, a):
        return cx+r*cos(a),.098+r*sin(a),z+.016*sin(a)
    for k in range(24):
        a = k*pi/12
        jaw = [(.0317,.001),(.0336,.002),(.0343,.001),(.0366,-.006),(.0317,-.009)]
        revolved_sector(mesh,point,jaw,a+.004,a+pi/12-.004,5,
                        ['trim_titanium','trim_pearl','hull_alloy','trim_sill','trim_dark'],'collector_clamp')
    # Taper both ends of the vanes. The smoothly curved normal follows the
    # glass envelope so a specular highlight crosses the rotor continuously.
    for i in range(24):
        base = i*pi/12
        blade = []
        for j in range(16,2,-1):
            z,r = dome[j]
            a = base + .62*(r/.032)**1.7
            width = .010 + .027*sin(pi*(j-3)/13)
            row = []
            for offset, height in ((-width,.00027),(0,.00053),(width,.00028)):
                c,t = cos(a+offset),sin(a+offset)
                normal = unit((r*c, r*t, z*(.032/.0355)**2))
                row.append(((cx+r*c,.098+r*t,z+height),normal))
            blade.append(row)
        for inner,outer in zip(blade,blade[1:]):
            for k in (0,1):
                points,normals = zip(inner[k],outer[k],outer[k+1],inner[k+1])
                mesh.quad(*points,*normals,'rotor_blade','collector_turbine')
    for direction in (-1,1):
        for (z0,r0),(z1,r1) in zip(profile[1:],profile[2:]):
            girder(mesh,(cx,.098+direction*r0,z0+.0036),(cx,.098+direction*r1,z1+.0036),
                   .0011,'trim_titanium','collector_spine')
    # Facet the rhombus where it meets the retaining strap, with a recessed
    # inner glass and two small rings machined into the instrument housing.
    shoe = [(cx+x,.098+y) for x,y in ((-.0053,-.0018),(-.0012,-.0068),(.0012,-.0068),(.0053,-.0018),
                                      (.0053,.0018),(.0012,.0068),(-.0012,.0068),(-.0053,.0018))]
    add_extruded_xy(mesh,shoe,.035,.0389,'trim_sill','collector_hub')
    bezel = [(.0388,.00468),(.0398,.00479),(.0401,.00466),(.0402,.00436),(.0402,.00398),
             (.03994,.00372),(.04048,.00358),(.04048,.00305),(.0401,.00276),
             (.0414,.00243),(.042,.0017),(.0422,0)]
    finishes = ['trim_titanium','trim_pearl','hull_alloy','trim_sill','trim_dark','trim_titanium',
                'trim_pearl','trim_sill','collector_blue','collector_blue','collector_blue']
    add_lathe_z(mesh,cx,.098,bezel,finishes,['collector_lens']*len(finishes),48,open_stern=True)


def field_channels(mesh, cx, side):
    for a in (0,pi):
        # The slim dark belt follows the airfoil and turns up under the forward hood.
        def belt(z, width, lift):
            angle = a + cos(a)*(-.44 + .36*smooth(-.35,-.025,z))
            return z,angle-width,angle+width,lift
        zs = [-.505+i*.022 for i in range(23)]
        engine_strip(mesh,cx,[belt(z,.091,.00055) for z in zs], 'trim_dark','coil_recess',6)
        for i,z in enumerate(zs[:-1]):
            width = .057*(.36+.64*smooth(-.51,-.41,z))
            engine_strip(mesh,cx,[belt(u,width,.00091) for u in (z+.001,z+.021)],
                         'coil_blue',f'coil_{side}_{i:02d}',4)
            engine_strip(mesh,cx,[belt(u,.077,.0011) for u in (z,z+.0009)],
                         'trim_titanium','coil_isolator',4)


def exhaust(mesh, cx, side):
    def point(r, z, a):
        return cx+.019*r*cos(a), .054+.0135*r*sin(a), z-.009*r*sin(a)
    # The same canted aperture contains the vanes and the CPU particle origin.
    profile = [(1,-.550),(.955,-.551),(.9,-.551),(.86,-.549),(.78,-.550),(.52,-.553),(.43,-.555)]
    finishes = ['trim_pearl','trim_titanium','trim_sill','engine_ring','engine_ring','trim_glass']
    for i in range(96):
        a,b = i*pi/48,(i+1)*pi/48
        for (r,z),(s,w),mat in zip(profile,profile[1:],finishes):
            panel(mesh,(point(r,z,a),point(r,z,b),point(s,w,b),point(s,w,a)),
                  (cos(a)*.25,sin(a)*.25-.6,-1),mat,'nozzle_shroud')
        mesh.triangle(point(.43,-.555,a),point(.43,-.555,b),point(0,-.56,a),
                      (0,-.6,-1),(0,-.6,-1),(0,0,-1),'engine_ring','nozzle_'+side)
        if i%3 == 0:
            panel(mesh,(point(.54,-.5535,a),point(.77,-.5509,a+.12),
                        point(.77,-.5509,a+.16),point(.54,-.5535,a+.05)),
                  (0,-.6,-1),'trim_titanium','nozzle_vanes')


def nacelle_fairings(mesh, cx, sign):
    # Stepped shoulder over the field ring. Each hood returns under the lip.
    for flank in (1,-1):
        def edge(z):
            return .12 + .19*smooth(-.24,-.048,z) + .44*(1-smooth(-.282,-.229,z))

        def ribbon(z, a, b, offset):
            return (z,a,b,offset) if flank>0 else (z,pi-b,pi-a,offset)

        shoulder = [-.274,-.257,-.233,-.185,-.119,-.075,-.046,-.021,-.011]
        for lo,hi,material,group in [(-.055,-.025,'trim_dark','cowl_shadow'),
                                      (-.025,.018,'trim_titanium','cowl_lip'),
                                      (.018,.075,'hull_alloy','cowl_facet')]:
            engine_strip(mesh,cx,[ribbon(z,edge(z)+lo,edge(z)+hi,.0014) for z in shoulder],
                         material,group,3)
        for i,(z,w) in enumerate(zip(shoulder,shoulder[1:])):
            def hood(z, lift):
                # Recessed dorsal raceway between the two shoulder covers.
                return ribbon(z,edge(z)+.075,pi*.5-.076,lift)
            height = .00118 if i>3 else .00160
            engine_strip(mesh,cx,[hood(z,.00018),hood(z+.00052,height),hood(w-.00052,height),hood(w,.00018)],
                         'hull_silver' if i%3 else 'hull_plating','collector_hood',23)
        # Under the split covers, a scalloped exhaust duct with independent louvers.
        for i in range(15):
            z = -.493+i*.0095
            engine_strip(mesh,cx,[ribbon(u,.67,1.49,.00086) for u in (z,z+.0086)],
                         'trim_sill','fin_duct',8)
            engine_strip(mesh,cx,[ribbon(u,.68,1.49,h) for u,h in
                         ((z,.00089),(z+.0006,.00159),(z+.0026,.00159),(z+.0032,.00089))],
                         'trim_titanium','fin_heat_sink',8)
            engine_strip(mesh,cx,[ribbon(u,.76,1.41,.00169) for u in (z+.001,z+.0021)],
                         'coil_blue','fin_louvre',8)
        # The fixed clevis straddles the hinge at the front of each movable cover.
        for delta in (-.0023,.0023):
            x = cx+flank*.005+delta
            girder(mesh,(x,.101,-.321),(x,.104,-.335),.0019,'trim_titanium','fin_hinge')
        girder(mesh,(cx+flank*.002,.102,-.328),(cx+flank*.008,.102,-.328),
               .0018,'trim_sill','fin_hinge')
        # The piston foot remains on the duct and its upper end follows the lid.
        for z in (-.39,-.462):
            angle = .93 if flank > 0 else pi-.93
            foot = engine_skin(cx,z,angle,.00083)
            head = engine_skin(cx,z,angle,.0051 if z > -.4 else .0046)
            girder(mesh,foot,head,.0015,'fin_piston','fin_actuator')
        # The shader rotates each solid lid about the forward hinge.
        fin = [(-.537,1.00,.0020),(-.512,.74,.0030),(-.481,.61,.0051),
               (-.402,.52,.0078),(-.359,.49,.0055),(-.336,.78,.0022),(-.328,1.28,.0019)]
        for i, (z,a,lift) in enumerate(fin):
            if i == 0:
                continue
            w,b,last_lift = fin[i-1]
            for inward in (0,.00135):
                rows = [ribbon(w,b,1.537,last_lift-inward),ribbon(z,a,1.537,lift-inward)]
                engine_strip(mesh,cx,rows,'fin_inner' if inward else 'fin_skin','warp_fin',20,inside=inward>0)
            for edge0,edge1 in ((a,b),(1.537,1.537)):
                wall = [engine_skin(cx,u,t if flank>0 else pi-t,h) for u,t,h in
                        ((w,edge1,last_lift),(w,edge1,last_lift-.00135),(z,edge0,lift-.00135),(z,edge0,lift))]
                panel(mesh,wall,unit(cross(sub(wall[1],wall[0]),sub(wall[3],wall[0]))),'fin_inner','fin_bevel')
        for z,a,lift in (fin[0],fin[-1]):
            # Close each transverse end with its own face normal.
            start, end = ribbon(z,a,1.537,lift)[1:3]
            normal = (0,0,-1 if z == fin[0][0] else 1)
            for j in range(20):
                t0 = start+(end-start)*j/20
                t1 = start+(end-start)*(j+1)/20
                panel(mesh,[engine_skin(cx,z,t,h) for t,h in
                            ((t0,lift),(t1,lift),(t1,lift-.00135),(t0,lift-.00135))],
                      normal,'fin_inner','fin_bevel')
        # Slim inboard and outboard service panels; keep paint clear of the vents.
        for i in range(7):
            z = -.286+i*.024
            for a,b,mat in ((-.92,-.57,'hull_alloy'),(-.86,-.78,'trim_sill'),(-.77,-.74,'trim_titanium')):
                engine_strip(mesh,cx,[ribbon(u,a,b,.00072 if mat=='hull_alloy' else .00098)
                                       for u in (z,z+.0229)],mat,'field_service',7)
    # A ceramic cap over the dorsal power line ahead of the hinges.
    for i in range(12):
        z = -.323+i*.022
        engine_strip(mesh,cx,[(u,1.495,1.647,.0009) for u in (z,z+.021)],
                     'trim_titanium' if i in (0,11) else 'hull_alloy','power_spine',6)
    for i in range(10):
        z = -.319+i*.004
        engine_strip(mesh,cx,[(u,1.532,1.61,.0014) for u in (z,z+.0028)],'trim_dark','spine_vents',4)
    # Stencil coordinates on the outboard skin. Mirror reading direction on the far engine.
    def paint(x,y):
        z = -.383 - sign*.00239*x
        angle = .151 + y*.065
        return engine_skin(cx,z,angle if sign>0 else pi-angle,.00084)
    for i,letter in enumerate('NCC-1701'):
        strokes = list(STENCIL[letter])
        if letter == 'N':
            strokes.append('06 40')
        elif letter == '1':
            strokes.append('04 26')
        for stroke in strokes:
            xy = [((i-3.5)*6+int(x)-2,int(y)-3) for x,y in stroke.split()]
            for (x,y),(u,v) in zip(xy,xy[1:]):
                dx,dy = mul(unit((v-y,x-u,0)),.46)[:2]
                panel(mesh,[paint(x+dx,y+dy),paint(u+dx,v+dy),paint(u-dx,v-dy),paint(x-dx,y-dy)],
                      (sign,.15,0),'trim_ink','nacelle_registry')


def nacelle(mesh, sign, side):
    cx = sign * ENGINE_X
    engine_strip(mesh,cx,[(z,0,2*pi,0) for z,*_ in ENGINE_SECTIONS],
                 'hull_silver','nacelle_'+side,128)
    collector(mesh,cx,side)
    field_channels(mesh,cx,side)
    exhaust(mesh,cx,side)
    nacelle_fairings(mesh,cx,sign)


def shuttle():
    mesh = Mesh()
    # Shuttle Seven: a tapered eight-chine pressure hull, sloped windshield,
    # twin outriggers and an aft boarding ramp. All dimensions are ship-local.
    def section(z, w, bottom, top):
        return [(x, y, z) for x, y in (
            (-w * .82, bottom), (w * .82, bottom), (w, bottom + .002),
            (w, top - .0025), (w * .70, top), (-w * .70, top),
            (-w, top - .0025), (-w, bottom + .002))]
    frames = [section(*row) for row in (
        (-.022, .008, -.005, .005), (-.018, .010, -.0058, .0072),
        (.004, .010, -.0058, .0072), (.012, .009, -.0058, .006),
        (.020, .0075, -.0054, .0016), (.024, .0062, -.0047, .0004))]
    for i, (aft, fore) in enumerate(zip(frames, frames[1:])):
        for j, p in enumerate(aft):
            k = (j + 1) % len(aft)
            n = cross(sub(aft[k], p), sub(fore[j], p))
            material = "trim_glass" if i == 3 and j in (3, 4, 5) else "trim_pearl"
            if j in (0, 1, 7):
                material = "hull_light"
            panel(mesh, (p, aft[k], fore[k], fore[j]), n, material, "shuttle_hull")
    for end, normal in ((frames[0], (0, 0, -1)), (frames[-1], (0, 0, 1))):
        for i in range(1, 7):
            mesh.triangle(end[0], end[i], end[i + 1], normal, normal, normal, "hull_light", "shuttle_caps")
    aft_panel(mesh, (0, -.0002, -.0221), (.0125, .0083), "trim_ink", "boarding_ramp")
    aft_panel(mesh, (0, -.0006, -.0222), (.011, .0068), "hull_dark", "boarding_ramp")
    aft_panel(mesh, (0, .0039, -.0223), (.0105, .00085), "window_cabin", "shuttle_strip")
    # A painted 7, oriented for ships following it into the bay.
    aft_panel(mesh, (0, .0013, -.0224), (.0033, .0007), "trim_pearl", "seven")
    panel(mesh, [(-.00165, .00135, -.0224), (-.0008, .00135, -.0224),
                 (.00115, -.0027, -.0224), (.0003, -.0027, -.0224)], (0, 0, -1), "trim_pearl", "seven")
    for sign in (-1, 1):
        x = sign * .015
        add_extruded_xy(mesh, [(.008, -.004), (.015, -.006), (.015, -.0038), (.008, -.0008)],
                        -.016, .008, "hull_light", "shuttle_wing", sign < 0)
        add_lathe_z(mesh, x, -.0036,
                    [(-.024, 0), (-.0238, .0010), (-.02365, .00125), (-.02392, .00132),
                     (-.02385, .00195), (-.024, .0021), (-.02385, .00238), (-.023, .0028),
                     (-.021, .003), (.008, .003), (.011, .0025), (.013, .0012), (.013, 0)],
                    ["shuttle_drive", "trim_ink", "trim_titanium", "shuttle_drive", "trim_dark",
                     "trim_titanium", "trim_ink", "hull_mid", "trim_pearl", "trim_carmine",
                     "hull_mid", "window_amber"], ["shuttle_nacelle"] * 12, 24)
        # Recessed hinges, a safety stripe and two position lamps flank the ramp.
        for y in (-.0031, .0018):
            add_box(mesh, (sign*.00585, y, -.02237), (.00046,.00049,.00030), "trim_sill", "ramp_lock")
            aft_panel(mesh, (sign*.00585, y, -.02269), (.00070,.00026), "trim_brass", "ramp_latch")
        aft_panel(mesh, (sign*.0071, .001, -.02215), (.0011, .0040), "trim_titanium", "shuttle_vent")
        for j in range(5):
            aft_panel(mesh, (sign*.0071, .0025-j*.00061, -.02222), (.00089,.00020),
                      "trim_ink", "shuttle_louvres")
        aft_panel(mesh, (sign*.0070, -.002, -.02225), (.0013,.00055), "window_red", "shuttle_tail")
        aft_panel(mesh, (sign*.0037, -.001, -.02228), (.00023,.0041), "trim_stripe", "ramp_edge")
        # Recessed thruster rings and heat exchanger fins around the aft glow.
        for k in range(12):
            a = k * pi/6
            add_cylinder_patch_z(mesh, x, -.021, -.017, .00305, -.0036, a-.071, a+.071,
                                 "trim_titanium", "thruster_grille", 1)
        for k in range(3):
            z = -.014 + .008*k
            add_cylinder_patch_z(mesh, x, z, z+.00072, .00305, -.0036, 0, 2*pi,
                                 "trim_titanium", "thruster_bands", 16)
        for k in range(6):
            aft_panel(mesh, (sign*(.0058 - k*.00050), -.0032, -.02245), (.00024,.00065),
                      "trim_titanium", "ramp_tread")
        for i in range(4):
            z = -.014 + i * .005
            panel(mesh, [(sign * .0101, y, z + dz) for y, dz in
                         ((.001, 0), (.0033, 0), (.0033, .0035), (.001, .0035))],
                  (sign, 0, 0), "window_cabin" if i != 1 else "trim_glass", "shuttle_windows")
        add_box(mesh, (sign * .0066, -.007, -.003), (.001, .001, .014), "trim_dark", "landing_skid")
        add_box(mesh, (sign * .0178, -.0037, -.010), (.00035, .0004, .003),
                "window_green" if sign > 0 else "window_red", "shuttle_light")
        add_box(mesh, (sign * .0101, -.0008, -.0065), (.00025, .0007, .010), "trim_carmine", "shuttle_stripe")
        add_box(mesh, (sign * .0051, .0073, -.0075), (.0007, .0004, .009), "hull_mid", "shuttle_rack")
    add_box(mesh, (0, .0075, -.012), (.003, .00045, .0033), "trim_ink", "shuttle_antenna")
    add_box(mesh, (0, .00794, -.012), (.0018, .00014, .0015), "window_amber", "shuttle_beacon")
    craft = Mesh()
    craft.attach(mesh, (.27, .32, .32), (0, 0, 0), (0, 0, 0))
    return craft


def girder(mesh, start, end, width, material="hull_satin", group="dock_truss"):
    axis = unit(sub(end, start))
    side = unit(cross(axis, (0, 0, 1) if abs(axis[2]) < .9 else (1, 0, 0)))
    up = cross(axis, side)
    offsets = [mul(add(mul(side, x), mul(up, y)), width*.5) for x, y in ((-1,-1),(1,-1),(1,1),(-1,1))]
    for i, a in enumerate(offsets):
        b = offsets[(i+1)%4]
        panel(mesh, (add(start,a), add(start,b), add(end,b), add(end,a)), add(a,b), material, group)
    for p, sign in ((start,-1),(end,1)):
        panel(mesh, [add(p,a) for a in offsets], mul(axis,sign), material, "dock_joint" if group == "dock_truss" else group)


RING_CENTER = (2.46, .094, -.29)


def ring_skin(mesh, a0, a1, profile, materials, group, steps):
    cx, cy, cz = RING_CENTER
    for step in range(steps):
        a, b = [a0 + (a1 - a0) * i / steps for i in (step, step + 1)]
        for (r, y), (s, z), material in zip(profile, profile[1:], materials):
            points = [(cx + radius * cos(t), cy + height, cz + radius * sin(t))
                      for radius, height, t in ((r, y, a), (s, z, a), (s, z, b), (r, y, b))]
            m = (a + b) * .5
            panel(mesh, points, ((y-z)*cos(m), s-r, (y-z)*sin(m)), material, group)


def habitation_ring(mesh):
    cx, cy, cz = RING_CENTER
    skin = [(1.357,-.070),(1.327,-.050),(1.327,.061),(1.355,.089),
            (1.566,.089),(1.595,.063),(1.595,-.053),(1.569,-.074),(1.357,-.070)]
    rings = ("hull_graphite", "hull_station_grey", "hull_station_ivory", "hull_station_ivory",
             "hull_light", "hull_station_grey", "hull_alloy", "hull_graphite")
    ring_skin(mesh, 0, 2*pi, skin, rings, "habitation_pressure_ring", 480)
    for sector in range(20):
        a0 = sector * pi/10
        a1 = a0 + pi/10
        a = (a0 + a1) / 2
        ring_skin(mesh, a0+.004, a1-.004, [(1.36,.0895),(1.53,.0895),(1.584,.0638)],
                  ["hull_station_ivory" if sector % 4 != 3 else "hull_alloy", "hull_plating"],
                  "habitation_armor", 12)
        # Pressure bulkhead collars visibly break the ring into separate neighborhoods.
        ring_skin(mesh, a0-.012, a0+.012,
                  [(1.358,-.082),(1.307,-.052),(1.307,.065),(1.348,.100),(1.575,.100),
                   (1.613,.069),(1.613,-.057),(1.575,-.084),(1.358,-.082)],
                  ["hull_graphite", "hull_station_ivory", "hull_mid", "hull_station_ivory",
                   "hull_satin", "hull_station_ivory", "hull_mid", "hull_graphite"], "ring_bulkhead", 2)
        ring_skin(mesh, a0+.016, a1-.016, [(1.321,.027),(1.321,.015)], ["hull_dark"],
                  "observation_reveal", 12)
        ring_skin(mesh, a0+.016, a1-.016, [(1.603, -.001),(1.603, .006)], ["hull_dark"],
                  "ring_utility_band", 12)
        for facade, radius in enumerate((1.322, 1.600)):
            for deck in range(11):
                if deck in (3, 8):
                    continue
                y = -.035 + deck * DECK
                for bay in range(13):
                    if bay % 4 == 3 or (deck < 3 and sector % 5 == 0):
                        continue
                    angle = a0 + .027 + bay * .0218
                    width = (3.3 if deck in (7, 10) else 2.25) / METRES / radius
                    shade = (bay * 3 + deck * 5 + sector * 7) % 13
                    material = ("window_cabin" if shade < 3 else "window_dusk" if shade < 7
                                else "window_frost" if shade < 9 else "trim_glass")
                    row = [(radius, y + PANE), (radius, y)] if facade == 0 else [(radius, y), (radius, y + PANE)]
                    # Inner and outer facades have opposite radial normals.
                    ring_skin(mesh, angle, angle + width, list(reversed(row)), [material], "ring_cabin_panes", 1)
        for i in range(4):
            theta = a - .081 + i * .055
            center = (cx + 1.48 * cos(theta), cy + .096, cz + 1.48 * sin(theta))
            add_box(mesh, center, (.011, .007, .010), "hull_alloy", "ring_maintenance_hatch")
        if sector % 2 == 0:
            add_box(mesh, (cx+1.56*cos(a),cy+.100,cz+1.56*sin(a)), (.0032,.0038,.0032),
                    "trim_dark", "position_light_socket")
            add_box(mesh, (cx+1.56*cos(a),cy+.1044,cz+1.56*sin(a)), (.0015,.001,.0015),
                    "window_red", "position_light")
    # Eight pressurized spokes lead to a tall traffic-control and utility core.
    for sector in range(8):
        a = sector * pi/4
        basis = (cos(a), 0, sin(a))
        across = (-sin(a), 0, cos(a))
        origin = (cx, cy-.017, cz)
        for sign in (-1, 1):
            offset = add(origin,mul(across,sign*.025))
            girder(mesh, add(offset,mul(basis,.233)), add(offset,mul(basis,1.355)), .032, "hull_station_ivory")
            for i in range(12):
                pivot = add(offset,mul(basis,.295+i*.082))
                girder(mesh, add(pivot,(0,-.048,0)), add(pivot,mul(basis,.061)), .009, "hull_mid")
        girder(mesh, add(origin,mul(basis,.214)), add(origin,mul(basis,1.359)), .044, "hull_dark")
        for i in range(24):
            center = add(origin,add(mul(basis,.28+i*.043), (0,.025,0)))
            add_box(mesh, center, (.009, .0014, .008), "window_linen", "spoke_maintenance_light")
    hub = Mesh()
    add_lathe_y(hub, 0,
                [(0,.64),(.014,.64),(.026,.38),(.070,.32),(.128,.296),(.159,.269),(.166,.23),
                 (.218,.195),(.218,.19),(.20,.147),(.178,.132),(.162,-.14),(.222,-.18),
                 (.22,-.237),(.133,-.306),(.079,-.45),(0,-.45)],
                ["trim_titanium", "hull_graphite", "hull_mid", "hull_station_ivory", "hull_alloy", "hull_light",
                 "hull_station_ivory", "trim_dark", "hull_station_grey", "hull_silver", "hull_mid", "hull_alloy",
                 "hull_station_grey", "hull_station_ivory", "hull_dark", "hull_station_grey"], ["traffic_control"]*16, 96)
    for j in range(11):
        y = .139 + j*DECK
        radius = min(.218, .178 + (y-.132) * .022 / .015 + max(y-.147,0)*(.018/.043-.022/.015)) + .0007
        for i in range(88):
            if i % 11 in (0, 1, 8):
                continue
            a = i*pi/44
            add_cylinder_patch_y(hub, 0, y, y+PANE, radius+.0006, a, a+.026,
                                 "window_linen" if (i+j)%5 < 2 else "window_dusk", "traffic_control_panes", 1)
    for sign in (-1, 1):
        girder(hub, (sign*.039,.38,0), (sign*.135,.44,.021), .006, "trim_titanium")
        girder(hub, (sign*.135,.44,.021), (sign*.135,.54,.021), .003, "trim_titanium")
        add_box(hub, (sign*.135,.542,.021), (.0017,.0014,.0017), "window_red", "comms_obstruction_light")
    mesh.attach(hub, (1,1,1), (0,0,0), RING_CENTER)


def port_superstructure(mesh):
    """Stepped transfer decks, open dry-dock arcs and the freight spindle."""
    cx, cy, cz = RING_CENTER
    core = Mesh()
    profile = [(0,2.22),(.008,2.22),(.017,1.82),(.082,1.74),(.094,1.51),(.23,1.43),
               (.245,1.34),(.17,1.31),(.19,1.19),(.49,1.08),(.52,1.01),(.52,.95),
               (.46,.91),(.46,.86),(.31,.80),(.28,.65),(.13,.43),(.08,.23),
               (.08,-.27),(.32,-.42),(.335,-.54),(.29,-.57),(.29,-.76),(.48,-.83),
               (.46,-.92),(.27,-1.07),(.18,-1.46),(.103,-1.57),(.056,-1.95),(.019,-2.31),(0,-2.31)]
    finish = ['trim_titanium','hull_mid','hull_silver','hull_graphite','hull_alloy','hull_station_ivory',
              'trim_dark','hull_graphite','hull_station_ivory','hull_alloy','trim_glass','hull_mid',
              'hull_station_grey','hull_silver','hull_graphite','hull_plating','trim_titanium',
              'hull_dark','hull_mid','hull_station_ivory','trim_titanium','hull_dark','hull_plating',
              'hull_station_grey','hull_alloy','hull_graphite','hull_satin','trim_titanium','hull_mid','trim_dark']
    add_lathe_y(core, 0, profile, finish, ['orbital_spindle'] * len(finish), 192)
    for y, radius, rows in ((.959,.521,7),(.866,.461,4),(-.72,.291,5)):
        for row in range(rows):
            h = y + DECK * row
            for index in range(192):
                if index%16 in (0,1) or (index*11 + row*3)%17 < 5:
                    continue
                a = index*pi/96
                glass = 'window_dusk' if (index//16+row)%3 else 'window_linen'
                add_cylinder_patch_y(core, 0, h, h+PANE, radius, a, a+.018, glass, 'axial_gallery', 1)
    for k in range(12):
        a = k*pi/6
        radial = (cos(a),0,sin(a))
        crown = add(mul(radial,.28), (0,1.14,0))
        tip = add(crown,(0,.44 if k%3 == 0 else .18,0))
        girder(core,crown,tip,.026,'hull_station_ivory')
        girder(core,tip,add(tip,(0,.18,0)),.004,'trim_titanium')
        add_box(core,add(tip,(0,.18,0)),(.004,.004,.004),'window_red','antenna_beacon')
        girder(core,add(mul(radial,.32),(0,-.95,0)),add(mul(radial,.072),(0,-1.81,0)),.032,'hull_alloy')
    mesh.attach(core, (1,1,1), (0,0,0), RING_CENTER)

    def point(angle, radius, height):
        return (cx+radius*cos(angle), cy+height, cz+radius*sin(angle))

    # Upper berths share a narrow continuous transit rail. The gaps between
    # pairs of insulated sheds expose the bracing and the ring below.
    for radius, level, width, sectors, name in ((2.055,.71,.124,16,'high_port'), (1.02,-.78,.092,8,'freight_port')):
        rail = [(radius-width,level-.034),(radius-width,level+.024),(radius-.02,level+.024),
                (radius-.02,level-.034),(radius-width,level-.034)]
        ring_skin(mesh,0,2*pi,rail,['hull_station_grey','hull_plating','hull_mid','hull_graphite'],name+'_rail',sectors*12)
        for k in range(sectors):
            half = pi/sectors
            a = 2*k*half
            arc = .89*half if k%4 != 2 else .55*half
            base = point(a,1.46,.0)
            node = point(a,radius-.055,level)
            girder(mesh,base,node,.046,'hull_station_ivory')
            # Triangulated side webs between the two load paths of each ring support.
            tangent = (-sin(a),0,cos(a))
            span = sub(node,base)
            for sign in (-1,1):
                offset = mul(tangent,sign*.052)
                girder(mesh,add(base,offset),add(node,offset),.012,'hull_graphite','ring_stringer')
                for j in range(10):
                    p = add(base,mul(span,j/10))
                    q = add(base,mul(span,(j+1)/10))
                    if j%2 == 0:
                        p = add(p,offset)
                    else:
                        q = add(q,offset)
                    girder(mesh,p,q,.006,'hull_satin','ring_web')
            for side in (-1,1):
                girder(mesh,base,point(a+side*half*.72,radius-.065,level),.016,'trim_titanium')
            if k%2 == 0:
                anchor = point(a,.35,1.00 if level>0 else -.87)
                girder(mesh,anchor,node,.038,'hull_alloy')
                girder(mesh,point(a,.293,.76 if level>0 else -.99),node,.015,'hull_mid')
            profile = [(radius-width+.016,level-.062),(radius-width+.016,level+.07),
                       (radius-.033,level+.118),(radius+width*.70,level+.096),
                       (radius+width,level+.054),(radius+width,level+.026),
                       (radius+width-.014,level+.017),(radius+width-.014,level-.023),
                       (radius+width,level-.032),(radius+width,level-.066),
                       (radius+.012,level-.107),(radius-width+.016,level-.062)]
            surfaces = ['hull_graphite','hull_plating','hull_station_ivory','hull_silver','hull_station_grey',
                        'trim_titanium','trim_glass','trim_sill','hull_station_ivory','hull_alloy','hull_dark']
            ring_skin(mesh,a-arc,a+arc,profile,surfaces,name+'_shed',12)
            for end in (a-arc,a+arc):
                normal = (sin(end),0,-cos(end)) if end<a else (-sin(end),0,cos(end))
                for u, v in zip(profile, profile[1:]):
                    mesh.triangle(point(end, radius, level), point(end, *u), point(end, *v),
                                  normal, normal, normal, 'hull_mid', name+'_cap')
                add_box(mesh,point(end,radius+.03,level+.106),(.006,.005,.006),'window_amber','port_clearance_light')
            for n in range(12):
                mid = a-arc+arc*(n+.5)/6
                rad = radius+width-.011
                for deck in (-2,0,2):
                    y = level+DECK*deck
                    glow = 'window_frost' if (k+n+deck)%4 else 'window_linen'
                    ring_skin(mesh,mid-arc*.054,mid+arc*.054,[(rad,y+PANE),(rad,y)],[glow],name+'_gallery',1)
                    inside = radius-width+.013
                    ring_skin(mesh,mid-arc*.039,mid+arc*.039,[(inside,y),(inside,y+PANE)],[glow],name+'_inboard',1)
                if n%3 == 1:
                    girder(mesh,point(mid,radius-.082,level+.095),point(mid,radius+.067,level+.116),.015,'hull_mid')
            if level > 0 and k%4 == 0:
                for side in (-1,1):
                    start = point(a+side*.06,radius,level+.10)
                    end = add(start,(0,.284,0))
                    girder(mesh,start,end,.018,'hull_graphite')
                    girder(mesh,end,point(a+side*.06,radius-.25,level+.415),.015,'hull_station_ivory')
                    add_box(mesh,end,(.004,.005,.004),'window_red','crane_beacon')


def terminal_canopy(mesh, z):
    # Chamfered cornice with a recessed belt under the roof and split fascia plates.
    outline = [(.441,-.121),(.451,-.127),(.681,-.127),(.695,-.113),
               (.695,.113),(.681,.127),(.451,.127),(.441,.121)]
    rings = []
    for h, inset in ((.149,.007),(.152,0),(.157,0),(.159,.002),(.163,.002),
                     (.164,0),(.170,0),(.174,.005)):
        rings.append([(.568+(x-.568)*(1-inset/.127),h,z+dz*(1-inset/.127)) for x,dz in outline])
    finishes = ['trim_sill','hull_satin','trim_titanium','hull_graphite','trim_sill','hull_station_ivory','hull_alloy']
    for ring, upper, finish in zip(rings,rings[1:],finishes):
        for j in range(8):
            k = (j+1)%8
            normal = cross(sub(upper[j],ring[j]),sub(ring[k],ring[j]))
            panel(mesh,(ring[j],upper[j],upper[k],ring[k]),normal,finish,'terminal_roof_fascia')
    for ring, direction in ((rings[0],-1),(rings[-1],1)):
        normal = (0,direction,0)
        for j in range(1,7):
            mesh.triangle(ring[0],ring[j],ring[j+1],normal,normal,normal,'hull_station_grey','terminal_observation_roof')
    for sign in (-1,1):
        for j in range(10):
            x = .461+j*.023
            add_box(mesh,(x,.161,z+sign*.126),(.009,.001,.0008), 'trim_titanium','fascia_grille')
            if j%3 == 0:
                add_box(mesh,(x,.161,z+sign*.127),(.003,.00062,.00048),'window_warm','fascia_lamp')
            add_box(mesh,(x,.136,z+sign*.1205),(.010,.0035,.00065),'hull_satin','observation_sill')
            add_box(mesh,(x,.14,z+sign*.121),(.009,.00056,.00054),'window_warm','observation_strip')


def terminal_services(mesh, z):
    # The roof is accessible from the rear service spine. The two coolant headers
    # feed the radiator cassettes, leaving a lighted maintenance gallery between them.
    for side in (-1,1):
        face = z+side*.120
        for i in range(20):
            x = .446+i*.013
            glass = ('window_cool','window_warm','trim_glass','window_cool')[i%4]
            gallery_window(mesh, (x,.146,face+side*.00018), (0,0,side), .009,.0033,.0024,
                           glass,'concourse')
            if i%4 == 0:
                add_box(mesh,(x-.006,.147,face+side*.003),(.0018,.0068,.004),
                        'hull_station_ivory','concourse_buttress')
        add_box(mesh,(.566,.153,z+side*.126),(.133,.0016,.0035),'trim_sill','concourse_drip_edge')
        for n in range(6):
            x = .458+n*.042
            add_box(mesh,(x,.174,z+side*.071),(.0198,.0035,.039),'hull_graphite','terminal_heat_sink')
            for edge in (-1,1):
                add_box(mesh,(x+edge*.019,.178,z+side*.071),(.001,.002,.039),
                        'hull_station_ivory','radiator_cheek')
            for vane in range(9):
                dz = side*(.039+vane*.008)
                girder(mesh, (x-.018,.178,z+dz),(x+.018,.178,z+dz),.0036,
                       'hull_radiator','terminal_heat_vane')
            for edge in (-1,1):
                dx = x+edge*.012
                girder(mesh,(dx,.18,z+side*.025),(dx,.177,z+side*.041),.0026,
                       'trim_titanium','coolant_feed')
            # The braced outriggers connect the overhanging roof to each vertical pier.
            anchor = .441+n*.0756
            girder(mesh,(anchor,.10,z+side*.115),(anchor,.122,z+side*.133),.004,
                   'hull_alloy','gallery_brace')
            add_box(mesh,(anchor,.122,z+side*.121),(.004,.0025,.015),'hull_satin','gallery_bracket')
            for h in (.045,.073,.101):
                add_box(mesh,(anchor+.038,h,z+side*.124),(.038,.0006,.0007),
                        'trim_sill','gallery_handrail')
                for post in range(5):
                    add_box(mesh,(anchor+.004+post*.017,h-.0015,z+side*.124),
                            (.00055,.0016,.00055),'trim_titanium','gallery_stanchion')
        for edge in (-1,1):
            dz = side*(.022+edge*.0035)
            girder(mesh,(.445,.180,z+dz),(.689,.180,z+dz),.0046,'trim_titanium','coolant_header')
            for n in range(7):
                x = .449+.039*n
                add_box(mesh,(x,.177,z+dz),(.0018,.0048,.0027),'hull_alloy','coolant_saddle')
        # A continuous protected gangway, with stanchions alternating with task lights.
        for n in range(21):
            x = .444+n*.012
            add_box(mesh,(x,.176,z+side*.012),(.00062,.002,.00062),'trim_titanium','roof_stanchion')
            if n%5 == 0:
                add_box(mesh,(x,.1785,z+side*.012),(.0009,.00048,.0009),'window_warm','roof_path_light')
        add_box(mesh,(.564,.1777,z+side*.012),(.121,.00045,.00045),'trim_titanium','roof_handrail')
        # Folded pressure ribs and dock door catches on the front face.
        for n in range(5):
            h = .036+n*.017
            add_box(mesh,(.425,h,z+side*.081),(.004,.008,.021),'hull_station_grey','terminal_jamb_plate')
            add_box(mesh,(.420,h,z+side*.074),(.0025,.005,.009),'hull_alloy','terminal_latch')
            add_box(mesh,(.417,h,z+side*.074),(.0008,.0015,.005),'trim_sill','terminal_latch_recess')
        for n in range(6):
            x = .438+.068*n
            girder(mesh,(x,.093,z+side*.05),(x,.116,z+side*.033),.004,'hull_satin','launch_knee')
            girder(mesh,(x,.115,z+side*.034),(x,.115,z),.005,'hull_alloy','launch_transom')
        for n in range(10):
            x = .708+n*.021
            add_box(mesh,(x,.147,z+side*.066),(.009,.004,.034),'hull_graphite','terminal_plant')
            add_box(mesh,(x,.151,z+side*.066),(.0084,.0016,.032),'hull_alloy','terminal_plant_lid')
    # A raised control rotunda and a pair of relay booms break the roofline.
    tower = Mesh()
    profile = [(0,.058),(.002,.058),(.002,.038),(.013,.035),(.018,.032),(.020,.031),
               (.020,.029),(.018,.028),(.018,.022),(.021,.021),(.022,.019),(.016,.016),(.016,0)]
    add_lathe_y(tower,0,profile,['window_red','trim_titanium','hull_graphite','hull_alloy','hull_silver',
                'hull_station_ivory','trim_titanium','trim_glass','trim_sill','hull_plating','hull_satin',
                'hull_station_grey'],['terminal_tower']*12,64)
    for i in range(18):
        a = i*pi/9
        facing = (cos(a),0,sin(a))
        gallery_window(tower,add(mul(facing,.01815),(0,.025,0)),facing,.0047,.0023,.0012,
                       'window_cool' if i%3 else 'window_warm','tower')
    mesh.attach(tower,(1,1,1),(0,0,0),(.754,.144,z))
    for sign in (-1,1):
        a = (.838,.158,z+sign*.064)
        b = (.848,.197,z+sign*.069)
        girder(mesh,(.838,.145,z+sign*.064),a,.012,'hull_station_grey','relay_base')
        for dx in (-.007,.007):
            girder(mesh,add(a,(dx,0,0)),b,.0017,'trim_titanium','relay_guy')
        girder(mesh,b,add(b,(0,.033,0)),.0015,'hull_silver','relay_aerial')
        add_box(mesh,add(b,(0,.033,0)),(.001,.001,.001),'window_red','relay_tip')


def transfer_collar(mesh):
    # Panelled overhangs on the close traffic hub. These clamp the spoke roots.
    def point(r,h,a):
        return r*cos(a),h,r*sin(a)

    for n in range(32):
        a = n*pi/16
        for r, h in ((.201,.14),(.118,.25),(.142,-.205)):
            profile = [(r-.021,h+.014),(r-.005,h+.007),(r+.005,h+.002),
                       (r+.005,h-.001),(r-.003,h-.002),(r-.021,h+.004)]
            revolved_sector(mesh,point,profile,a+.003,a+pi/16-.003,5,
                            ['hull_station_ivory','hull_alloy','trim_sill','hull_station_grey',
                             'hull_mid','hull_graphite'],'habitat_canopy')
        if n%2 == 0:
            for k in (-1,1):
                start = point(.087,.055,a+k*.04)
                end = point(.167,.076,a+k*.02)
                girder(mesh,start,end,.004,'trim_titanium','hub_cantilever')
            girder(mesh,point(.086,.048,a),point(.086,-.171,a),.014,'hull_satin','lift_trunk')
            # The girder has a square, axis-aligned cross-section.
            face = (round(cos(a)),0,round(sin(a)))
            for x,_,z in ((face[0],0,0),(0,0,face[2])):
                if x or z:
                    normal = (x,0,z)
                    mount = add(point(.086,0,a),mul(normal,.0073))
                    conduit(mesh,add(mount,(0,-.169,0)),add(mount,(0,.048,0)),
                            (-.010*z,0,.010*x),normal,'lift_supply')
            for deck in range(6):
                h = .031-deck*.036
                girder(mesh,point(.084,h,a),point(.099,h,a),.009,'hull_graphite','lift_bracket')


def yard_joint(mesh, x, y, z):
    for sign in (-1,1):
        # Joint end plates, shear pins and the paired hydraulic lines running through them.
        add_box(mesh,(x,y,z+sign*.0295),(.011,.010,.0015),'hull_satin','joint_plate')
        add_box(mesh,(x,y,z+sign*.031),(.007,.006,.0016),'trim_titanium','shear_block')
        for dx in (-.0075,.0075):
            for dy in (-.0065,.0065):
                add_box(mesh,(x+dx,y+dy,z+sign*.0315),(.0011,.0011,.0009),'hull_alloy','shear_pin')


def transfer_span(mesh, x0, x1, y, z, width, sections):
    """Pressurised cross-connection, exposed thermal circuit and accessible roof."""
    radius = width / 2
    # Bevel the long corners to run lighting and service rails above the windows.
    profile = [(z+radius*u,y+v) for u,v in
               ((-.74,-.045),(.74,-.045),(1,-.026),(1,.021),
                (.78,.037),(-.78,.037),(-1,.021),(-1,-.026))]
    add_extruded_yz(mesh,profile,x0,x1,'hull_station_grey','transfer_concourse')
    run = x1 - x0
    pitch = run / sections
    for sign in (-1,1):
        side = z+sign*radius
        wall = (0,0,sign)
        def band(x, level, w, h, lift, material, group):
            corners = [(x+dx*w,y+level+dy*h,side+sign*lift)
                       for dx,dy in ((-.5,-.5),(.5,-.5),(.5,.5),(-.5,.5))]
            panel(mesh,corners,wall,material,group)
        band((x0+x1)*.5, .008,run,.018,.0004,'trim_glass','transit_glazing')
        add_box(mesh, ((x0+x1)*.5,y+.018,side+sign*.002),(run*.5,.0015,.004),
                'hull_alloy','transit_sunshade')
        conduit(mesh,(x0,y-.014,side+sign*.0006),(x1,y-.014,side+sign*.0006),
                (0,.012,0),wall,'transit_coolant')
        offset = z+sign*radius*.60
        add_box(mesh, ((x0+x1)*.5,y+.039,offset),(run*.5,.003,.003),
                'trim_titanium','transit_rail')
        for j in range(sections):
            x = x0+(j+.5)*pitch
            for index in range(4):
                for deck in (-1,0,1):
                    if (index+2*j+deck)%7 == 0:
                        continue
                    glass = 'window_linen' if (j+deck)%3==0 else 'window_dusk'
                    band(x+(index-1.5)*pitch*.215,.008+deck*DECK,.0065,PANE,.00074,glass,'concourse_glazing')
            # Each 30 m pressure section has its own roof covers and end collar.
            add_box(mesh,(x,y+.038,z+sign*radius*.36),(pitch*.465,.0026,radius*.164),
                    'hull_station_ivory' if j%3 else 'hull_alloy','transit_cassette')
            if j%3 == 1:
                add_box(mesh,(x,y+.041,z+sign*radius*.36),(pitch*.29,.0011,radius*.11),
                        'hull_radiator','transit_grille')
            if j%2 == 0:
                add_box(mesh,(x,y+.042,offset),(.004,.0008,.00085),'window_frost','walkway_beacon')
    conduit(mesh,(x0,y+.0375,z),(x1,y+.0375,z),(0,0,width*.154),(0,1,0),'transit_roof_main')
    collar = [(z+(a-z)*1.046,y+(b-y)*1.135) for a,b in profile]
    for j in range(sections+1):
        x = x0+j*pitch
        add_extruded_yz(mesh,collar,x-.0024,x+.0024,'hull_satin','pressure_joint')
        if j%3 == 0:
            add_box(mesh,(x,y+.043,z),(.004,.0016,.008),'thermal_quilt','insulated_union')
    # Close-off bulkhead on the yard side with a sealed opening and a signal mast.
    for i in range(2):
        add_box(mesh,(x0-.001*(i+1),y-.002,z),(.00094,.025-i*.006,radius*(.62-.18*i)),
                'hull_plating' if i==0 else 'trim_sill','transit_airlock')
    for j in (-1,1):
        add_box(mesh,(x0-.003,y-.002,z+j*radius*.214),(.0007,.017,radius*.206),
                'hull_station_grey','transit_door')
        add_box(mesh,(x0-.0026,y+.016,z+j*radius*.54),(.0007,.0013,.0027),
                'window_amber','airlock_marker')


def station_terminal(mesh):
    # A real cavity. The launch direction is -X and the opening sits clear of the ship cradle.
    y, z = .040, -1.295
    terminal_services(mesh,z)
    for side in (-1, 1):
        add_box(mesh, (.66,y+.036,z+side*.081), (.234,.055,.025), "hull_station_ivory", "terminal_jamb")
        add_box(mesh, (.433,y+.039,z+side*.056), (.010,.042,.005), "trim_titanium", "terminal_door_track")
        add_box(mesh, (.421,y+.039,z+side*.053), (.002,.027,.0016), "window_amber", "terminal_jamb_light")
        for i in range(7):
            x = .452 + i*.049
            add_box(mesh, (x,y+.011,z+side*.048), (.017,.010,.0058), "bay_panel", "terminal_equipment_rack")
            add_box(mesh, (x,y+.076,z+side*.036), (.014,.0018,.0021), "window_linen", "terminal_ceiling_light")
            add_box(mesh, (x,y+.0009,z+side*.028), (.005,.001,.0009), "window_ice", "terminal_taxiway_light")
        # Projecting galleries with alternating occupied bays, sunshades and load frames.
        face = z+side*.108
        for deck in range(3):
            h = y+.013+deck*.028
            add_box(mesh,(.662,h,face),(.228,.009,.003),'trim_glass','terminal_gallery')
            add_box(mesh,(.662,h+.010,face+side*.005),(.229,.0018,.010),'hull_alloy','terminal_sunshade')
            for bay in range(36):
                x = .441+bay*.0126
                if bay%6 == 0:
                    add_box(mesh,(x,h,face+side*.006),(.003,.014,.008),'hull_station_grey','terminal_pier')
                else:
                    for row in (-1,0,1):
                        if (bay*11+row*5+deck*7)%13 < 3:
                            continue
                        glass = 'window_linen' if (bay//6+row)%2 else 'window_dusk'
                        y0 = h + row*DECK
                        add_box(mesh,(x,y0,face+side*.003),(.0050,PANE*.61,.0006),'trim_sill','terminal_frame')
                        pane = [(x+dx, y0+dy, face+side*.00368) for dx,dy in
                                ((-.0048,-PANE*.5),(.0048,-PANE*.5),(.0048,PANE*.5),(-.0048,PANE*.5))]
                        cabin_pane(mesh, pane, (0,0,side), glass, 'terminal_cabins', wide=True)
        for bay in range(6):
            x = .441+bay*.0756
            girder(mesh,(x,.026,face+side*.012),(x+.0756,.117,face+side*.012),.003,'trim_titanium')
            add_box(mesh,(x,.028,face+side*.015),(.002,.001,.001),'window_ice','terminal_edge_light')
    add_box(mesh,(.665,y-.012,z),(.241,.012,.108),"flight_deck","terminal_flight_deck")
    add_box(mesh,(.67,y+.091,z),(.247,.014,.112),"hull_station_grey","terminal_roof")
    add_box(mesh,(.900,y+.040,z),(.022,.042,.083),"hangar_dark","terminal_bulkhead")
    add_box(mesh,(.43,y+.081,z),(.014,.008,.082),"hull_station_ivory","terminal_header")
    # Glazed observation deck. Thin piers and lit ceiling reveals give the windows depth.
    terminal_canopy(mesh,z)
    add_box(mesh, (.571,.139,z), (.135,.0116,.120), "hangar_dark", "terminal_observation_deck")
    for bay in range(14):
        offset = (bay-6.5)*.0166
        add_box(mesh,(.433,.140,z+offset),(.0024,.0041,.0073),"trim_glass","terminal_glazing")
        add_box(mesh,(.4358,.1431,z+offset),(.0011,.0009,.0071),"window_linen","terminal_window_ceiling")
        add_box(mesh,(.431,.1334,z+offset),(.0038,.0027,.008),"hull_station_grey","terminal_window_sill")
        add_box(mesh,(.430,.140,z+offset-.008),(.0042,.007,.00085),"trim_titanium","terminal_mullion")
    for z in (-1.0, -.67, -.34, .25, .60):
        transfer_span(mesh,.407,.903,-.146,z,.142,10)
    # Long banks on the dark flank reject heat away from the occupied ring.
    for end in (-1, 1):
        anchor_z = -.29 + end*1.37
        girder(mesh,(2.48,.05,anchor_z),(2.48,-.183,anchor_z+end*.72),.040,"hull_mid")
        for column in range(5):
            x = 1.79 + column*.31
            girder(mesh,(2.48,-.16,anchor_z+end*.55),(x,-.16,anchor_z+end*.55),.018,"hull_graphite")
            for row in range(6):
                z = anchor_z + end*(.25 + row*.116)
                add_box(mesh,(x,-.162,z),(.141,.006,.053),"hull_radiator","radiator_panel")
                for i in range(5):
                    add_box(mesh,(x-.10+i*.05,-.155,z),(.0014,.0013,.048),"trim_titanium","radiator_cooling_loop")


def yard_spine(mesh):
    # A load path from the launch terminal to the underside of all the transit bridges.
    add_box(mesh,(.441,-.17,-.398),(.043,.046,1.022),'hull_graphite','yard_spine')
    add_box(mesh,(.44,-.17,-.12),(.16,.03,.043),'hull_alloy','transfer_lock')
    for z, x, top in ((-1.295,.48,.025),(-.641,.64,.024)):
        # Cargo lifts continue below the pressure deck, with twin outside
        # cable runs and cantilever stays bracing the gallery on both sides.
        profile = [(z+dz,y) for dz,y in ((-.039,-.138),(.039,-.138),(.039,-.100),
                   (.023,top),(-.023,top),(-.039,-.100))]
        add_extruded_yz(mesh,profile,x-.044,x+.044,'hull_station_grey','freight_lift')
        conduit(mesh,(x-.0443,-.12,z),(x-.0443,top,z),(0,0,.030),(-1,0,0),'lift_supply')
        for side in (-1,1):
            girder(mesh,(x,-.105,z+side*.028),(x+.125,top,z+side*.024),.012,
                   'hull_alloy','lift_cantilever')
            girder(mesh,(x-.044,-.124,z+side*.018),(x-.044,top,z+side*.018),.007,
                   'trim_titanium','lift_riser')
            for j in range(6):
                add_box(mesh,(x-.045,j*.022-.105,z+side*.018),(.004,.0028,.006),
                        'hull_satin','riser_clamp')
    # The near face is broken into pressure lockers. Main coolant lines run
    # between the roof walkway and the illuminated access hatches.
    conduit(mesh,(.3975,-.193,-1.40),(.3975,-.193,.61),(0,.022,0),(-1,0,0),'yard_coolant')
    for side in (-1,1):
        x = .441+side*.031
        girder(mesh,(x,-.123,-1.415),(x,-.123,.615),.006,'trim_titanium','spine_rail')
        conduit(mesh,(x,-.1197,-1.41),(x,-.1197,.61),(.0052,0,0),(0,1,0),'spine_power')
    for j in range(31):
        z = -1.384+j*.065
        add_box(mesh,(.441,-.17,z),(.045,.047,.0025),'hull_satin','spine_frame')
        if j%3 == 0:
            add_box(mesh,(.441,-.121,z),(.027,.003,.006),'hull_station_ivory','yard_crossover')
            add_box(mesh,(.400,-.12,z),(.003,.0012,.0018),'window_frost','yard_marker')
        elif j%3 == 1:
            add_box(mesh,(.441,-.122,z),(.019,.0024,.018),'hull_radiator','spine_vent')
        else:
            add_box(mesh,(.441,-.122,z),(.017,.003,.019),'hull_alloy','spine_hatch')
            add_box(mesh,(.441,-.118,z),(.008,.0016,.012),'thermal_quilt','spine_junction')
        if z >= -.54:
            continue
        add_box(mesh,(.397,-.154,z),(.003,.026,.026),'hull_station_grey','locker')
        for deck in range(5):
            y = -.161+deck*DECK
            for column in range(4):
                a = z+(column-1.5)*.011
                glass = 'window_dusk' if (column+deck)%3 else 'window_linen'
                panel(mesh,[(.3937,y+dy,a+dz) for dy,dz in ((0,-.003),(PANE,-.003),(PANE,.003),(0,.003))],
                      (-1,0,0),glass,'locker_windows')


def station():
    """A connected ring port. One open cradle is reserved for the Enterprise."""
    mesh = Mesh()
    habitation_ring(mesh)
    port_superstructure(mesh)
    station_terminal(mesh)
    transfer_span(mesh,.59,1.23,.059,-.61,.097,13)
    girder(mesh, (.58,-.131,.27), (1.36,.042,.27), .083, "hull_station_grey")
    hub = Mesh()
    profile = [(0,.55), (.007,.55), (.008,.40), (.04,.37), (.054,.28), (.093,.27),
               (.118,.25), (.118,.23), (.066,.22), (.067,.17), (.18,.155), (.201,.14),
               (.202,.09), (.17,.075), (.094,.055), (.082,-.17), (.142,-.205), (.142,-.237),
               (.064,-.26), (.042,-.40), (.019,-.44), (0,-.44)]
    add_lathe_y(hub, 0, profile, ["hull_alloy", "trim_titanium", "hull_dark", "hull_satin", "hull_mid",
                "hull_plating", "hull_dark", "trim_titanium", "hull_mid", "hull_light", "hull_silver",
                "hull_graphite", "hull_satin", "hull_plating", "hull_mid", "hull_alloy", "hull_dark",
                "trim_titanium", "hull_light", "hull_graphite", "hull_dark"], ["station_habitat"]*21, 160)
    for radius, base, decks in ((.2025,.093,8), (.1425,-.234,5), (.1186,.231,3)):
        for deck in range(decks):
            y = base + DECK*deck
            for i in range(152):
                if (i*17+deck*7)%13 < 4 or i%8 == 0:
                    continue
                a = 2*pi*i/152
                add_cylinder_patch_y(hub, 0, y, y+PANE, radius, a, a+.023,
                                     ("window_cool","window_linen","window_dusk","window_frost")[(i+deck)%4], "port_windows", 1)
    for i in range(16):
        a = i*pi/8
        x, z = cos(a), sin(a)
        girder(hub,(.071*x,.188,.071*z),(.202*x,.142,.202*z),.008,"trim_titanium")
        add_box(hub,(.203*x,.138,.203*z),(.003,.002,.003),"window_amber","hub_marker")
    transfer_collar(hub)
    mesh.attach(hub, (1,1,1), (0,0,0), (.63,0,-.12))
    yard_spine(mesh)
    for i in range(28):
        z = -.54 + i*.04
        add_box(mesh,(.397,-.167,z),(.004,.028,.016),"hull_light","workshop")
        add_box(mesh,(.392,-.148,z),(.001,.0013,.009),"window_linen","workshop_light")
    for z in (-.425, -.081, .243, .453):
        # Paired ribs and triangulated webs; the port side is low for the approach camera.
        points = [(-.368,.025),(-.368,-.142),(-.275,-.234),(.269,-.234),(.367,-.118),(.367,.215),(.277,.302),(.07,.302)]
        for (x,y),(u,v) in zip(points,points[1:]):
            for sign in (-1,1):
                girder(mesh,(x,y,z+sign*.020),(u,v,z+sign*.020),.010,"hull_alloy")
            steps = max(2,round(((x-u)**2+(y-v)**2)**.5/.039))
            p = (x,y,z-.02)
            for i in range(1,steps+1):
                q = (x+(u-x)*i/steps,y+(v-y)*i/steps,z+(.02 if i%2 else -.02))
                girder(mesh,p,q,.004,"trim_titanium")
                p = q
            yard_joint(mesh,x,y,z)
            for sign in (-1,1):
                girder(mesh,(x,y,z+sign*.026),(u,v,z+sign*.026),.002,'trim_sill','dock_service_line')
                for k in range(1,steps):
                    t = k/steps
                    add_box(mesh,(x+(u-x)*t,y+(v-y)*t,z+sign*.022),(.0036,.0036,.0058),
                            'hull_satin','dock_cleat')
            add_box(mesh,(x,y,z),(.013,.013,.029),"hull_plating","yard_knuckle")
            add_box(mesh,(x,y+.014,z),(.008,.0018,.018),"trim_stripe","dock_warning")
        for x,y in ((-.368,.034),(.07,.302),(.367,.212)):
            add_box(mesh,(x,y,z),(.016,.014,.033),"hull_mid","yard_beacon")
            add_box(mesh,(x,y+.011,z),(.017,.002,.034),'hull_station_ivory','beacon_overhang')
            add_box(mesh,(x,y-.012,z),(.017,.002,.034),'trim_titanium','beacon_base')
            for side in (-1,1):
                conduit(mesh,(x+side*.0164,y,z-.031),(x+side*.0164,y,z+.031),
                        (0,.012,0),(side,0,0),'beacon_conduit')
                add_box(mesh,(x+side*.014,y,z-.033),(.0024,.011,.002),'hull_alloy','beacon_fascia')
            add_box(mesh,(x,y+.015,z),(.004,.003,.006),"window_red","obstruction_light")
            add_box(mesh,(x,y,z+.034),(.012,.002,.001),"window_linen","yard_flood")
        for x in (-.23,-.13,0,.13,.23):
            add_box(mesh,(x,-.225,z),(.024,.006,.021),"hull_mid","dock_pad")
            add_box(mesh,(x,-.218,z),(.018,.001,.003),"window_ice","dock_flood")
    return mesh


def build():
    mesh = Mesh()

    # Primary hull: a broad, layered circular saucer with the same plan silhouette as the references.
    add_lathe_y(
        mesh, 0.228,
        [(0, .112), (.045, .112), (.15, .107), (.235, .100), (.300, .090),
         (.302, .0895), (.305, .089), (.333, .078), (.339, .0755), (.343, .0745),
         (.345, .0725), (.345, .071), (.343, .0705), (.343, .0655), (.344, .0648),
         (.344, .0633), (.343, .0625), (.343, .058), (.345, .057), (.345, .055),
         (.342, .053), (.336, .051), (.300, .041), (.230, .034), (.120, .029), (0, .026)],
        ["hull_mid", "hull_plating", "hull_silver", "hull_silver", "hull_mid", "hull_satin",
         "hull_alloy", "hull_light", "hull_plating", "hull_silver", "hull_satin",
         "trim_dark", "hull_dark", "hull_mid", "hull_graphite", "trim_dark", "hull_dark",
         "trim_dark", "hull_light", "hull_alloy", "hull_satin", "hull_satin",
         "hull_mid", "hull_graphite", "hull_mid"],
        ["saucer_top"] * 8 + ["saucer_rim"] * 13 + ["saucer_lower"] * 4, 384,
    )
    saucer_detail(mesh)

    # Tapered run from the bridge to the aft deck.
    add_extruded_yz(mesh, [(-.073, .082), (-.066, .091), (.02, .106), (.175, .123),
                            (.159, .092), (.012, .084)], -.012, .012, "hull_satin", "saucer_dorsal")

    # Paired impulse housings sit in the trailing saucer edge.
    for sign in (-1, 1):
        add_box(mesh, (sign * .073, .072, -.091), (.031, .012, .027), "hull_dark", "impulse_housing")
        add_box(mesh, (sign * .073, .074, -.118), (.026, .008, .002), "impulse_red", "impulse_glow")

    ship = Mesh()
    # Keep the bow at z=.573 while slimming the primary hull and moving the bridge forward.
    ship.attach(mesh, (.7595, .8, .78), (0, .064, .228), (0, .046, .304))
    neck(ship)
    engineering(ship)
    keel_service(ship)
    deflector(ship)
    bay = Mesh()
    hangar(bay)
    ship.attach(bay, (BAY_X, BAY_Y, .94), (0, -.071, -.432), (0, BAY_AXIS, BAY_Z))
    for sign, side in ((-1, "left"), (1, "right")):
        pylon(ship, sign, side)
        nacelle(ship, sign, side)
    mesh = ship

    triangles = mesh.write(OBJ_PATH)
    shuttle_triangles = shuttle().write(SHUTTLE_PATH)
    print(f"Wrote {STATION_PATH}: {station().write(STATION_PATH)} triangles")
    Mesh.write_materials()
    print(f"Wrote {SHUTTLE_PATH}: {shuttle_triangles} triangles")
    write_pbr_textures()
    xs = [p[0] for p in mesh.vertices]
    ys = [p[1] for p in mesh.vertices]
    zs = [p[2] for p in mesh.vertices]
    print(f"Wrote {OBJ_PATH} and {MTL_PATH}: {triangles} triangles, "
          f"bounds x[{min(xs):.4f},{max(xs):.4f}] y[{min(ys):.4f},{max(ys):.4f}] "
          f"z[{min(zs):.4f},{max(zs):.4f}]")


if __name__ == "__main__":
    build()
