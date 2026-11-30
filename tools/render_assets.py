#!/usr/bin/env python3
"""
Landian (蓝点) — Reproducible Blender/Cycles Design Asset Renderer.

Usage:
    blender -b -P tools/render_assets.py
    blender -b -P tools/render_assets.py -- --samples 96 --resolution 1024
    blender -b -P tools/render_assets.py -- --only icons hero

Renders all Landian 3D design assets with Cycles into design/renders/:
  a) App-Icon: adaptive foreground, Midnight Blue background, composite preview, monochrome silhouette
  b) Badge: isolated glossy Landian drop (#00A8E1) for app-icon overlays
  c) Hero graphics: liquid Landian drop flowing / dripping / sealed between Privat & Arbeit planes
  d) Onboarding & empty-state illustrations in matching drop/brushstroke/plane style
  e) Splash-screen burst sequence (8 keyframes) for Animated Vector / sprite reference

Requirements:
  - Blender 4.0+ / 5.x with Cycles enabled
  - No external assets or network access required (100% procedural)
"""

from __future__ import annotations

import argparse
import math
import os
import sys
from pathlib import Path
from typing import Iterable, Sequence

import bmesh
import bpy
from mathutils import Euler, Matrix, Vector


# ---------------------------------------------------------------------------
# Brand Tokens (sRGB hex)
# ---------------------------------------------------------------------------
HEX_LANDIAN_BLUE = "#00A8E1"
HEX_LANDIAN_BLUE_DEEP = "#0082B3"
HEX_MIDNIGHT_BLUE = "#232F3F"
HEX_MIDNIGHT_DEEP = "#18212D"
HEX_PRIVAT_WHITE = "#F5F7FA"
HEX_SLATE_MUTED = "#64748B"
HEX_DRIED_GREY = "#7B8794"


def hex_to_linear_rgba(hex_color: str, alpha: float = 1.0) -> tuple[float, float, float, float]:
    """Convert an sRGB hex string (#RRGGBB) to linear RGBA for Blender shaders."""
    h = hex_color.lstrip("#")
    r_s = int(h[0:2], 16) / 255.0
    g_s = int(h[2:4], 16) / 255.0
    b_s = int(h[4:6], 16) / 255.0

    def to_lin(c: float) -> float:
        return c / 12.92 if c <= 0.04045 else ((c + 0.055) / 1.055) ** 2.4

    return (to_lin(r_s), to_lin(g_s), to_lin(b_s), alpha)


def find_repo_root() -> Path:
    """Resolve repository root regardless of whether invoked from tools/ or design/."""
    script_path = Path(__file__).resolve()
    parent = script_path.parent
    if parent.name in ("tools", "design"):
        return parent.parent
    return Path.cwd()


# ---------------------------------------------------------------------------
# Scene & Cycles Setup
# ---------------------------------------------------------------------------
def clear_scene() -> None:
    """Reset the active Blender scene cleanly."""
    bpy.ops.wm.read_factory_settings(use_empty=True)


def configure_cycles(
    resolution: int = 1024,
    samples: int = 72,
    transparent: bool = True,
    view_transform: str = "AgX",
    exposure: float = 0.0,
) -> bpy.types.Scene:
    """Configure Cycles render settings with GPU auto-detection (Metal/CUDA/OptiX/HIP) and CPU fallback."""
    scene = bpy.context.scene
    scene.render.engine = "CYCLES"
    scene.render.resolution_x = resolution
    scene.render.resolution_y = resolution
    scene.render.resolution_percentage = 100
    scene.render.film_transparent = transparent
    scene.render.image_settings.file_format = "PNG"
    scene.render.image_settings.color_mode = "RGBA"
    scene.render.image_settings.color_depth = "8"
    scene.render.image_settings.compression = 15

    scene.cycles.samples = samples
    scene.cycles.use_adaptive_sampling = True
    scene.cycles.adaptive_threshold = 0.015
    scene.cycles.use_denoising = True
    scene.cycles.max_bounces = 8
    scene.cycles.diffuse_bounces = 4
    scene.cycles.glossy_bounces = 6
    scene.cycles.transmission_bounces = 6
    scene.cycles.transparent_max_bounces = 8

    # Try enabling GPU acceleration where available (Apple Silicon Metal, etc.)
    device_set = False
    try:
        prefs = bpy.context.preferences.addons["cycles"].preferences
        for dev_type in ("METAL", "OPTIX", "CUDA", "HIP", "ONEAPI"):
            try:
                prefs.compute_device_type = dev_type
                prefs.get_devices()
                gpu_devs = [d for d in prefs.devices if d.type == dev_type]
                if gpu_devs:
                    for d in prefs.devices:
                        d.use = d.type == dev_type
                    scene.cycles.device = "GPU"
                    device_set = True
                    break
            except Exception:
                continue
    except Exception:
        pass
    if not device_set:
        scene.cycles.device = "CPU"

    # Color management
    try:
        scene.view_settings.view_transform = view_transform
    except Exception:
        scene.view_settings.view_transform = "Standard"
    scene.view_settings.exposure = exposure
    scene.view_settings.gamma = 1.0

    return scene


def ensure_nodes(datablock) -> bpy.types.NodeTree:
    """Safely access node_tree without triggering Blender 5.x/6.0 use_nodes deprecation warnings."""
    if bpy.app.version < (5, 0, 0) and hasattr(datablock, "use_nodes"):
        datablock.use_nodes = True
    return datablock.node_tree


def setup_world(bg_hex: str = "#101822", strength: float = 0.14) -> None:
    """Create a subtle studio reflection environment (kept transparent in film output)."""
    scene = bpy.context.scene
    world = bpy.data.worlds.new("LandianStudioWorld")
    scene.world = world
    nt = ensure_nodes(world)
    nt.nodes.clear()

    out = nt.nodes.new("ShaderNodeOutputWorld")
    bg = nt.nodes.new("ShaderNodeBackground")
    bg.inputs["Color"].default_value = hex_to_linear_rgba(bg_hex)
    bg.inputs["Strength"].default_value = strength
    nt.links.new(bg.outputs["Background"], out.inputs["Surface"])


def add_area_light(
    name: str,
    location: Sequence[float],
    target: Sequence[float],
    energy: float,
    size: float,
    size_y: float | None = None,
    color: Sequence[float] = (1.0, 1.0, 1.0),
    spread_deg: float = 110.0,
    specular_only: bool = False,
) -> bpy.types.Object:
    """Add a softbox area light aimed precisely at target."""
    light_data = bpy.data.lights.new(name=name, type="AREA")
    light_data.energy = energy
    light_data.color = tuple(color)
    if size_y is not None:
        light_data.shape = "RECTANGLE"
        light_data.size = size
        light_data.size_y = size_y
    else:
        light_data.shape = "DISK"
        light_data.size = size
    if hasattr(light_data, "spread"):
        light_data.spread = math.radians(spread_deg)

    obj = bpy.data.objects.new(name=name, object_data=light_data)
    bpy.context.collection.objects.link(obj)
    obj.location = Vector(location)
    direction = Vector(target) - obj.location
    obj.rotation_euler = direction.to_track_quat("-Z", "Y").to_euler()
    if specular_only:
        obj.visible_diffuse = False
        obj.visible_shadow = False
        obj.visible_transmission = False
    return obj


def setup_studio_lighting(target: Sequence[float] = (0.0, 0.0, 0.0), scale: float = 1.0) -> None:
    """
    Calibrated product-studio lighting preserving exact brand colors (#00A8E1 & #232F3F):
      - Low-energy diffuse key/fill preserves saturated paint body & deep Midnight Blue
      - Specular-only clearcoat glint strip creates crisp wet-lacquer reflections without washing out albedo
    """
    tx, ty, tz = target
    # Balanced primary key light (top-left-front)
    add_area_light(
        "KeySoftbox",
        location=(tx - 2.3 * scale, ty + 2.2 * scale, tz + 3.8 * scale),
        target=target,
        energy=44.0 * (scale ** 2),
        size=2.2 * scale,
        size_y=1.4 * scale,
        color=(1.0, 0.995, 0.99),
        spread_deg=82.0,
    )
    # Specular-only wet clearcoat highlight strip (crisp pure-white liquid reflection)
    add_area_light(
        "WetGlintStrip",
        location=(tx - 1.35 * scale, ty + 1.55 * scale, tz + 3.2 * scale),
        target=target,
        energy=120.0 * (scale ** 2),
        size=0.62 * scale,
        size_y=0.20 * scale,
        color=(1.0, 1.0, 1.0),
        spread_deg=60.0,
        specular_only=True,
    )
    # Cool cyan-tinted rim light (bottom-right) separating meniscus edge cleanly
    add_area_light(
        "RimLight",
        location=(tx + 2.8 * scale, ty - 2.5 * scale, tz + 1.7 * scale),
        target=target,
        energy=36.0 * (scale ** 2),
        size=2.2 * scale,
        size_y=0.65 * scale,
        color=(0.72, 0.93, 1.0),
        spread_deg=85.0,
    )
    # Secondary specular rim glint along lower-right curve
    add_area_light(
        "WetRimGlint",
        location=(tx + 2.2 * scale, ty - 2.1 * scale, tz + 1.4 * scale),
        target=target,
        energy=78.0 * (scale ** 2),
        size=1.4 * scale,
        size_y=0.14 * scale,
        color=(0.86, 0.97, 1.0),
        spread_deg=55.0,
        specular_only=True,
    )
    # Gentle neutral fill light so dark surfaces keep crisp form without washing out
    add_area_light(
        "SoftFill",
        location=(tx + 2.8 * scale, ty + 2.0 * scale, tz + 3.5 * scale),
        target=target,
        energy=14.0 * (scale ** 2),
        size=4.2 * scale,
        color=(0.90, 0.96, 1.0),
        spread_deg=120.0,
    )


def add_camera(
    location: Sequence[float],
    target: Sequence[float],
    lens: float = 65.0,
    ortho: bool = False,
    ortho_scale: float = 3.2,
) -> bpy.types.Object:
    """Create and activate a studio camera aimed at target."""
    cam_data = bpy.data.cameras.new("StudioCamera")
    if ortho:
        cam_data.type = "ORTHO"
        cam_data.ortho_scale = ortho_scale
    else:
        cam_data.type = "PERSP"
        cam_data.lens = lens
        cam_data.sensor_width = 36.0
    cam_obj = bpy.data.objects.new("StudioCamera", cam_data)
    bpy.context.collection.objects.link(cam_obj)
    cam_obj.location = Vector(location)
    direction = Vector(target) - cam_obj.location
    cam_obj.rotation_euler = direction.to_track_quat("-Z", "Y").to_euler()
    bpy.context.scene.camera = cam_obj
    return cam_obj


# ---------------------------------------------------------------------------
# Materials
# ---------------------------------------------------------------------------
def set_input(node: bpy.types.Node, names: Sequence[str], value) -> None:
    """Set the first matching input socket name on a Principled BSDF (Blender 3/4/5 safe)."""
    for name in names:
        if name in node.inputs:
            node.inputs[name].default_value = value
            return


def make_landian_paint_material(
    name: str = "LandianWetPaint",
    hex_color: str = HEX_LANDIAN_BLUE,
    roughness: float = 0.06,
    coat_weight: float = 1.0,
    coat_roughness: float = 0.012,
    subsurface_weight: float = 0.08,
    subsurface_scale: float = 0.035,
    emission_strength: float = 0.0,
) -> bpy.types.Material:
    """Fresh wet glossy paint shader in Landian Blue (#00A8E1): Principled BSDF, high clearcoat, subtle SSS."""
    mat = bpy.data.materials.new(name=name)
    nt = ensure_nodes(mat)
    bsdf = nt.nodes["Principled BSDF"]

    base_rgba = hex_to_linear_rgba(hex_color)
    set_input(bsdf, ["Base Color"], base_rgba)
    set_input(bsdf, ["Metallic"], 0.0)
    set_input(bsdf, ["Roughness"], roughness)
    set_input(bsdf, ["IOR"], 1.49)
    set_input(bsdf, ["Specular IOR Level", "Specular"], 0.58)
    set_input(bsdf, ["Coat Weight", "Clearcoat"], coat_weight)
    set_input(bsdf, ["Coat Roughness", "Clearcoat Roughness"], coat_roughness)
    set_input(bsdf, ["Coat IOR"], 1.56)
    set_input(bsdf, ["Subsurface Weight", "Subsurface"], subsurface_weight)
    set_input(bsdf, ["Subsurface Scale"], subsurface_scale)
    set_input(bsdf, ["Subsurface Radius"], (0.08, 0.45, 0.95))
    set_input(bsdf, ["Emission Color"], base_rgba)
    set_input(bsdf, ["Emission Strength"], emission_strength)
    return mat


def make_architectural_surface_material(
    name: str,
    hex_color: str,
    roughness: float = 0.34,
    metallic: float = 0.04,
    coat_weight: float = 0.14,
    coat_roughness: float = 0.18,
    specular_level: float = 0.38,
) -> bpy.types.Material:
    """Clean Dieter Rams architectural anodized / porcelain surface material."""
    mat = bpy.data.materials.new(name=name)
    nt = ensure_nodes(mat)
    bsdf = nt.nodes["Principled BSDF"]
    set_input(bsdf, ["Base Color"], hex_to_linear_rgba(hex_color))
    set_input(bsdf, ["Metallic"], metallic)
    set_input(bsdf, ["Roughness"], roughness)
    set_input(bsdf, ["Specular IOR Level"], specular_level)
    set_input(bsdf, ["Coat Weight"], coat_weight)
    set_input(bsdf, ["Coat Roughness"], coat_roughness)
    return mat


def make_matte_dried_material(name: str = "DriedPaintGrey") -> bpy.types.Material:
    """Muted, dried, matte grey material for the isolated/closed bridge state."""
    mat = bpy.data.materials.new(name=name)
    nt = ensure_nodes(mat)
    bsdf = nt.nodes["Principled BSDF"]
    set_input(bsdf, ["Base Color"], hex_to_linear_rgba(HEX_DRIED_GREY))
    set_input(bsdf, ["Roughness"], 0.78)
    set_input(bsdf, ["Specular IOR Level"], 0.18)
    set_input(bsdf, ["Coat Weight"], 0.0)
    return mat


def make_flat_white_emission_material(name: str = "MonochromeWhite") -> bpy.types.Material:
    """Pure flat white shader for crisp Android 13+ monochrome silhouette export."""
    mat = bpy.data.materials.new(name=name)
    nt = ensure_nodes(mat)
    nt.nodes.clear()
    out = nt.nodes.new("ShaderNodeOutputMaterial")
    em = nt.nodes.new("ShaderNodeEmission")
    em.inputs["Color"].default_value = (1.0, 1.0, 1.0, 1.0)
    em.inputs["Strength"].default_value = 1.0
    nt.links.new(em.outputs["Emission"], out.inputs["Surface"])
    return mat


def make_shadow_catcher_material(name: str = "ShadowCatcher") -> bpy.types.Material:
    mat = bpy.data.materials.new(name=name)
    nt = ensure_nodes(mat)
    bsdf = nt.nodes["Principled BSDF"]
    set_input(bsdf, ["Base Color"], (0.15, 0.18, 0.22, 1.0))
    set_input(bsdf, ["Roughness"], 0.6)
    return mat


# ---------------------------------------------------------------------------
# Procedural Geometry Helpers
# ---------------------------------------------------------------------------
def apply_smooth_and_subsurf(obj: bpy.types.Object, levels: int = 2) -> None:
    """Apply smooth shading and Catmull-Clark subdivision for silky liquid reflections."""
    mesh = obj.data
    if isinstance(mesh, bpy.types.Mesh):
        mesh.polygons.foreach_set("use_smooth", [True] * len(mesh.polygons))
        mesh.update()
    if levels > 0:
        mod = obj.modifiers.new("Subsurf", "SUBSURF")
        mod.levels = levels
        mod.render_levels = levels


def landian_contour_radius(theta: float, organic_amount: float = 1.0) -> float:
    """
    Signature Landian drop contour r(theta) — organic fluid asymmetry without jagged noise.
    Shared across icon, badge, splash end-frame, and VectorDrawable export for 100% brand unity.
    """
    wave = (
        0.115 * math.cos(theta - 0.52)
        + 0.088 * math.cos(2.0 * theta + 1.05)
        + 0.068 * math.cos(3.0 * theta - 0.85)
        + 0.030 * math.sin(4.0 * theta + 0.42)
        + 0.015 * math.cos(5.0 * theta - 1.70)
    )
    return 1.0 + organic_amount * wave


def create_organic_drop_mesh(
    name: str,
    radius: float = 0.86,
    height: float = 0.34,
    organic_amount: float = 1.0,
    elongate_x: float = 1.0,
    elongate_y: float = 1.0,
    dome_roundness: float = 0.78,
    segments: int = 80,
    rings: int = 36,
    material: bpy.types.Material | None = None,
) -> bpy.types.Object:
    """
    Create a watertight, quad-manifold 3D glossy liquid drop with realistic surface-tension
    meniscus edge and smooth dome curvature.
    """
    bm = bmesh.new()
    bmesh.ops.create_uvsphere(bm, u_segments=segments, v_segments=rings, radius=1.0)

    for v in bm.verts:
        vx, vy, vz = v.co.x, v.co.y, v.co.z
        rho = math.hypot(vx, vy)
        theta = math.atan2(vy, vx)

        # Horizontal fluid contour with soft fullness near the meniscus
        r_contour = landian_contour_radius(theta, organic_amount)
        rho_shaped = (rho ** 0.88) if rho > 1e-6 else 0.0
        if rho > 1e-6:
            ux = vx / rho
            uy = vy / rho
        else:
            ux, uy = 0.0, 0.0

        x = ux * rho_shaped * radius * r_contour * elongate_x
        y = uy * rho_shaped * radius * r_contour * elongate_y

        # Vertical liquid meniscus profile (plump domed top, soft surface-tension contact underneath)
        meniscus_mid = 0.27
        if vz >= 0.0:
            z_norm = meniscus_mid + (1.0 - meniscus_mid) * (vz ** dome_roundness)
        else:
            z_norm = meniscus_mid * (1.0 - ((-vz) ** 0.72))

        # Subtle organic surface undulation on the wet top dome
        ripple = 0.032 * organic_amount * math.cos(2.0 * theta - 0.6) * (rho ** 2) * (1.0 - rho ** 2)
        z = max(0.0, height * (z_norm + ripple))

        v.co = Vector((x, y, z))

    mesh = bpy.data.meshes.new(name)
    bm.to_mesh(mesh)
    bm.free()

    obj = bpy.data.objects.new(name, mesh)
    bpy.context.collection.objects.link(obj)
    apply_smooth_and_subsurf(obj, levels=1)
    if material is not None:
        obj.data.materials.append(material)
    return obj


# Exact satellite droplet specs: (x, y, radius, height, stretch_along_radial, organic)
LANDIAN_SATELLITES: tuple[tuple[float, float, float, float, float, float], ...] = (
    (0.86, 0.64, 0.165, 0.145, 1.24, 0.25),   # Upper-right medium splash droplet
    (-0.84, -0.58, 0.132, 0.125, 1.18, 0.20), # Lower-left companion droplet
    (-0.62, 0.76, 0.088, 0.095, 1.14, 0.15),  # Upper-left delicate micro-droplet
    (0.68, -0.78, 0.108, 0.108, 1.22, 0.22),  # Lower-right accent droplet
)


def create_landian_drop_assembly(
    material: bpy.types.Material,
    scale: float = 1.0,
    center: Sequence[float] = (0.0, 0.0, 0.0),
    organic_amount: float = 1.0,
    satellite_spread: float = 1.0,
    satellite_scale: float = 1.0,
    main_radius: float = 0.76,
    main_height: float = 0.34,
) -> list[bpy.types.Object]:
    """Build the complete Landian drop motif: main organic paint blob + 4 surrounding glossy droplets."""
    cx, cy, cz = center
    objs: list[bpy.types.Object] = []

    main_drop = create_organic_drop_mesh(
        name="LandianMainDrop",
        radius=main_radius * scale,
        height=main_height * scale,
        organic_amount=organic_amount,
        material=material,
    )
    main_drop.location = Vector((cx, cy, cz))
    objs.append(main_drop)

    if satellite_scale > 0.01:
        for idx, (sx, sy, sr, sh, stretch, org) in enumerate(LANDIAN_SATELLITES, start=1):
            px = cx + sx * scale * satellite_spread
            py = cy + sy * scale * satellite_spread
            angle = math.atan2(sy, sx)
            sat = create_organic_drop_mesh(
                name=f"LandianSplatter_{idx}",
                radius=sr * scale * satellite_scale,
                height=sh * scale * satellite_scale,
                organic_amount=org,
                elongate_x=stretch,
                elongate_y=1.0 / math.sqrt(stretch),
                dome_roundness=0.72,
                segments=48,
                rings=24,
                material=material,
            )
            sat.location = Vector((px, py, cz))
            sat.rotation_euler = Euler((0.0, 0.0, angle), "XYZ")
            objs.append(sat)

    return objs


def create_rounded_slab(
    name: str,
    width: float,
    depth: float,
    thickness: float,
    corner_radius: float = 0.22,
    bevel_edge: float = 0.028,
    material: bpy.types.Material | None = None,
) -> bpy.types.Object:
    """Create a sleek, precision-chamfered Dieter Rams rounded architectural card/slab."""
    bm = bmesh.new()
    hw = width * 0.5 - corner_radius
    hd = depth * 0.5 - corner_radius
    steps_per_corner = 10

    corners = [
        (hw, hd, 0.0, math.pi * 0.5),
        (-hw, hd, math.pi * 0.5, math.pi),
        (-hw, -hd, math.pi, math.pi * 1.5),
        (hw, -hd, math.pi * 1.5, math.pi * 2.0),
    ]
    verts_bot = []
    for cx, cy, a0, a1 in corners:
        for i in range(steps_per_corner):
            t = i / steps_per_corner
            ang = a0 + (a1 - a0) * t
            vx = cx + corner_radius * math.cos(ang)
            vy = cy + corner_radius * math.sin(ang)
            verts_bot.append(bm.verts.new((vx, vy, -thickness)))

    face_bot = bm.faces.new(verts_bot)
    extruded = bmesh.ops.extrude_face_region(bm, geom=[face_bot])
    top_verts = [ele for ele in extruded["geom"] if isinstance(ele, bmesh.types.BMVert)]
    bmesh.ops.translate(bm, verts=top_verts, vec=(0.0, 0.0, thickness))
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)

    # Smooth edge chamfer on top and bottom rims
    bmesh.ops.bevel(
        bm,
        geom=list(bm.edges),
        offset=bevel_edge,
        offset_type="OFFSET",
        segments=5,
        profile=0.55,
        affect="EDGES",
        clamp_overlap=True,
    )

    mesh = bpy.data.meshes.new(name)
    bm.to_mesh(mesh)
    bm.free()

    obj = bpy.data.objects.new(name, mesh)
    bpy.context.collection.objects.link(obj)
    apply_smooth_and_subsurf(obj, levels=0)
    if material is not None:
        obj.data.materials.append(material)
    return obj


def create_metaball_liquid(
    name: str,
    balls: Sequence[tuple[tuple[float, float, float], float, tuple[float, float, float]]],
    material: bpy.types.Material,
    resolution: float = 0.022,
    threshold: float = 0.58,
) -> bpy.types.Object:
    """
    Create a true physical surface-tension liquid mesh using high-resolution Metaballs.
    Each item in `balls` is ((x, y, z), radius, (scale_x, scale_y, scale_z)).
    """
    mb_data = bpy.data.metaballs.new(name)
    mb_data.resolution = resolution
    mb_data.render_resolution = resolution * 0.82
    mb_data.threshold = threshold

    for pos, rad, scl in balls:
        el = mb_data.elements.new(type="ELLIPSOID")
        el.co = Vector(pos)
        el.radius = rad
        el.size_x = scl[0]
        el.size_y = scl[1]
        el.size_z = scl[2]

    mb_obj = bpy.data.objects.new(name, mb_data)
    bpy.context.collection.objects.link(mb_obj)
    mb_data.materials.append(material)
    return mb_obj


def create_brushstroke_ribbon(
    name: str,
    points: Sequence[tuple[float, float, float, float]],
    material: bpy.types.Material,
    thickness: float = 0.06,
    bevel_res: int = 12,
) -> bpy.types.Object:
    """
    Create a sleek, tapered 3D glossy paint brushstroke curve.
    Each point is (x, y, z, radius_factor).
    """
    curve_data = bpy.data.curves.new(name=name, type="CURVE")
    curve_data.dimensions = "3D"
    curve_data.resolution_u = 28
    curve_data.bevel_depth = thickness
    curve_data.bevel_resolution = bevel_res
    curve_data.use_fill_caps = True

    spline = curve_data.splines.new(type="NURBS")
    spline.points.add(len(points) - 1)
    for i, (x, y, z, r) in enumerate(points):
        spline.points[i].co = (x, y, z, 1.0)
        spline.points[i].radius = r
    spline.use_endpoint_u = True
    spline.order_u = min(4, len(points))

    obj = bpy.data.objects.new(name, curve_data)
    bpy.context.collection.objects.link(obj)
    # Flatten slightly in Z so it reads like a tactile thick paint brushstroke
    obj.scale = Vector((1.0, 1.0, 0.42))
    obj.data.materials.append(material)
    return obj


def add_shadow_catcher_plane(z: float = -0.002, size: float = 12.0) -> bpy.types.Object:
    """Add an invisible shadow-catcher floor so subtle grounding contact shadows survive transparency."""
    bm = bmesh.new()
    bmesh.ops.create_grid(bm, x_segments=1, y_segments=1, size=size * 0.5)
    mesh = bpy.data.meshes.new("ShadowCatcherFloor")
    bm.to_mesh(mesh)
    bm.free()
    obj = bpy.data.objects.new("ShadowCatcherFloor", mesh)
    bpy.context.collection.objects.link(obj)
    obj.location = Vector((0.0, 0.0, z))
    obj.is_shadow_catcher = True
    obj.data.materials.append(make_shadow_catcher_material())
    return obj


def render_to_file(output_path: Path) -> None:
    """Render the current scene to PNG."""
    output_path.parent.mkdir(parents=True, exist_ok=True)
    bpy.context.scene.render.filepath = str(output_path)
    bpy.ops.render.render(write_still=True)
    print(f"[landian-render] Saved: {output_path}")


# ---------------------------------------------------------------------------
# Asset Render Pipelines
# ---------------------------------------------------------------------------
def render_app_icons(out_dir: Path, resolution: int, samples: int) -> None:
    """
    Variant (a): App-Icon assets:
      - ic_launcher_foreground.png (Adaptive Icon safe zone, transparent PNG)
      - ic_launcher_background.png (Midnight Blue #232F3F clean studio surface)
      - ic_launcher_composite.png  (Complete icon preview on Midnight Blue #232F3F)
      - ic_launcher_monochrome.png (Android 13+ monochrome silhouette, transparent PNG)
    """
    # 1) Adaptive Icon Foreground (transparent, centered in 66/108 safe zone)
    clear_scene()
    configure_cycles(resolution=resolution, samples=samples, transparent=True, view_transform="AgX", exposure=-0.10)
    setup_world("#101924", strength=0.14)
    setup_studio_lighting((0.0, 0.0, 0.12), scale=1.0)
    add_camera(location=(0.0, -0.52, 3.65), target=(0.0, 0.0, 0.06), ortho=True, ortho_scale=3.45)

    paint_mat = make_landian_paint_material()
    create_landian_drop_assembly(paint_mat, scale=1.0)
    render_to_file(out_dir / "ic_launcher_foreground.png")

    # 2) Composite Preview on deep Midnight Blue #232F3F (matte plate prevents glare streaks)
    clear_scene()
    configure_cycles(resolution=resolution, samples=samples, transparent=False, view_transform="AgX", exposure=-0.05)
    setup_world("#101924", strength=0.14)
    setup_studio_lighting((0.0, 0.0, 0.12), scale=1.0)
    add_camera(location=(0.0, -0.46, 3.65), target=(0.0, 0.0, 0.06), ortho=True, ortho_scale=3.05)

    bg_mat = make_architectural_surface_material(
        "MidnightBgSurface", HEX_MIDNIGHT_BLUE, roughness=0.92, metallic=0.0, coat_weight=0.0, specular_level=0.05
    )
    bg_plate = create_rounded_slab("MidnightPlate", width=6.0, depth=6.0, thickness=0.2, corner_radius=0.05, bevel_edge=0.01, material=bg_mat)
    bg_plate.location = Vector((0.0, 0.0, -0.002))

    paint_mat = make_landian_paint_material()
    create_landian_drop_assembly(paint_mat, scale=1.0)
    render_to_file(out_dir / "ic_launcher_composite.png")

    # 3) Adaptive Icon Background (exact deep Midnight Blue #232F3F with subtle radial depth)
    clear_scene()
    configure_cycles(resolution=resolution, samples=max(24, samples // 2), transparent=False, view_transform="Standard", exposure=0.0)
    setup_world("#101924", strength=0.10)
    add_area_light("SubtleOverhead", (0.0, 0.35, 3.4), (0.0, 0.0, 0.0), energy=30.0, size=3.8, color=(0.90, 0.96, 1.0), spread_deg=110.0)
    add_camera(location=(0.0, 0.0, 3.6), target=(0.0, 0.0, 0.0), ortho=True, ortho_scale=3.45)

    bg_mat = make_architectural_surface_material(
        "MidnightAdaptiveBg", HEX_MIDNIGHT_BLUE, roughness=0.95, metallic=0.0, coat_weight=0.0, specular_level=0.04
    )
    bg_plate = create_rounded_slab("MidnightBgPlate", width=6.0, depth=6.0, thickness=0.2, corner_radius=0.05, bevel_edge=0.01, material=bg_mat)
    bg_plate.location = Vector((0.0, 0.0, 0.0))
    render_to_file(out_dir / "ic_launcher_background.png")

    # 4) Monochrome Themed Icon Silhouette (pure flat white on transparent, same adaptive safe zone)
    clear_scene()
    configure_cycles(resolution=resolution, samples=24, transparent=True, view_transform="Standard", exposure=0.0)
    add_camera(location=(0.0, 0.0, 3.65), target=(0.0, 0.0, 0.06), ortho=True, ortho_scale=3.45)
    mono_mat = make_flat_white_emission_material()
    create_landian_drop_assembly(mono_mat, scale=1.0)
    render_to_file(out_dir / "ic_launcher_monochrome.png")


def render_badge(out_dir: Path, resolution: int, samples: int) -> None:
    """Variant (b): Freigestellt glossy Landian drop badge filling ~84% of frame for icon corners."""
    clear_scene()
    configure_cycles(resolution=resolution, samples=samples, transparent=True, view_transform="AgX", exposure=-0.10)
    setup_world("#101924", strength=0.14)
    setup_studio_lighting((0.0, 0.0, 0.14), scale=1.0)
    add_camera(location=(0.0, -0.42, 3.65), target=(0.0, 0.0, 0.06), ortho=True, ortho_scale=2.45)

    paint_mat = make_landian_paint_material()
    create_landian_drop_assembly(paint_mat, scale=1.02)
    render_to_file(out_dir / "landian_badge.png")


def _build_hero_scene(
    state: str,
    out_path: Path,
    resolution: int,
    samples: int,
) -> None:
    """
    Variant (c): Startscreen Hero-Grafik — two sculptural surfaces (Privat light, Arbeit Midnight Blue)
    with the Landian paint drop flowing ('flow'), dripping ('drip'), or dried/sealed ('sealed') between them.
    """
    clear_scene()
    configure_cycles(resolution=resolution, samples=samples, transparent=True, view_transform="AgX", exposure=-0.05)
    setup_world("#101924", strength=0.14)
    setup_studio_lighting((0.0, 0.0, 0.18), scale=1.35)
    # Framed cleanly with balanced whitespace on all 4 sides (no clipped card edges)
    add_camera(location=(0.0, -4.35, 3.95), target=(0.0, -0.02, 0.02), lens=48.0)

    # Left architectural plane: "Privat" (Crisp porcelain white)
    privat_mat = make_architectural_surface_material(
        "PrivatSurface", HEX_PRIVAT_WHITE, roughness=0.28, metallic=0.02, coat_weight=0.16, coat_roughness=0.16
    )
    privat_slab = create_rounded_slab(
        "PrivatCard", width=1.62, depth=2.04, thickness=0.13, corner_radius=0.22, bevel_edge=0.028, material=privat_mat
    )
    privat_slab.location = Vector((-1.06, 0.0, 0.0))
    privat_slab.rotation_euler = Euler((0.0, math.radians(-3.5), math.radians(4.0)), "XYZ")

    # Right architectural plane: "Arbeit" (Deep Midnight Blue #232F3F)
    arbeit_mat = make_architectural_surface_material(
        "ArbeitSurface", HEX_MIDNIGHT_BLUE, roughness=0.40, metallic=0.04, coat_weight=0.12, coat_roughness=0.22, specular_level=0.25
    )
    arbeit_slab = create_rounded_slab(
        "ArbeitCard", width=1.62, depth=2.04, thickness=0.13, corner_radius=0.22, bevel_edge=0.028, material=arbeit_mat
    )
    arbeit_slab.location = Vector((1.06, 0.0, 0.0))
    arbeit_slab.rotation_euler = Euler((0.0, math.radians(3.5), math.radians(-4.0)), "XYZ")

    paint_mat = make_landian_paint_material()

    if state == "flow":
        balls = [
            ((-0.82, 0.04, 0.09), 0.56, (1.12, 0.98, 0.36)),
            ((-0.56, -0.06, 0.11), 0.42, (1.05, 0.85, 0.38)),
            ((-0.24, 0.00, 0.16), 0.31, (1.28, 0.62, 0.46)),
            ((0.00, 0.03, 0.19), 0.29, (1.35, 0.56, 0.44)),
            ((0.25, -0.01, 0.16), 0.32, (1.28, 0.64, 0.46)),
            ((0.58, -0.05, 0.10), 0.46, (1.08, 0.90, 0.38)),
            ((0.88, 0.05, 0.09), 0.60, (1.15, 1.02, 0.36)),
            ((1.12, -0.18, 0.08), 0.34, (0.95, 0.88, 0.34)),
        ]
        create_metaball_liquid("LandianBridgeFlow", balls, paint_mat, resolution=0.020, threshold=0.56)

        splashes = [
            (-0.18, 0.56, 0.12, 0.125, 0.095, 0.3),
            (0.24, -0.52, 0.11, 0.110, 0.088, -0.4),
            (0.62, 0.68, 0.08, 0.085, 0.072, 0.8),
            (-0.66, -0.62, 0.08, 0.092, 0.075, -0.7),
            (0.02, 0.42, 0.16, 0.065, 0.060, 0.1),
        ]
        for i, (sx, sy, sz, sr, sh, ang) in enumerate(splashes, start=1):
            d = create_organic_drop_mesh(
                f"HeroSplash_{i}", radius=sr, height=sh, organic_amount=0.22, elongate_x=1.25, elongate_y=0.88, material=paint_mat
            )
            d.location = Vector((sx, sy, sz))
            d.rotation_euler = Euler((0.0, 0.0, ang), "XYZ")

    elif state == "drip":
        left_balls = [
            ((-0.84, 0.04, 0.09), 0.52, (1.08, 0.96, 0.36)),
            ((-0.52, 0.00, 0.10), 0.30, (1.15, 0.72, 0.38)),
        ]
        right_balls = [
            ((0.84, -0.02, 0.09), 0.52, (1.08, 0.96, 0.36)),
            ((0.52, 0.02, 0.10), 0.30, (1.15, 0.72, 0.38)),
        ]
        create_metaball_liquid("LandianDripLeft", left_balls, paint_mat, resolution=0.020, threshold=0.58)
        create_metaball_liquid("LandianDripRight", right_balls, paint_mat, resolution=0.020, threshold=0.58)

        for i, (dx, dy, dz, dr, dh) in enumerate([
            (-0.18, 0.06, 0.16, 0.135, 0.115),
            (0.14, -0.07, 0.15, 0.125, 0.108),
            (0.01, 0.34, 0.14, 0.075, 0.070),
        ], start=1):
            d = create_organic_drop_mesh(
                f"BridgeDrip_{i}", radius=dr, height=dh, organic_amount=0.18, elongate_x=1.22, elongate_y=0.90, material=paint_mat
            )
            d.location = Vector((dx, dy, dz))

    else:
        dried_mat = make_matte_dried_material()
        d_left = create_organic_drop_mesh("SealedDropLeft", radius=0.44, height=0.16, organic_amount=0.85, material=dried_mat)
        d_left.location = Vector((-0.94, 0.02, 0.02))
        d_right = create_organic_drop_mesh("SealedDropRight", radius=0.44, height=0.16, organic_amount=0.85, material=dried_mat)
        d_right.location = Vector((0.94, -0.02, 0.02))
        d_right.rotation_euler = Euler((0.0, 0.0, math.radians(150.0)), "XYZ")

    render_to_file(out_path)


def render_heroes(out_dir: Path, resolution: int, samples: int) -> None:
    """Render all 3 Startscreen hero bridge states."""
    _build_hero_scene("flow", out_dir / "hero_bridge_flow.png", resolution, samples)
    _build_hero_scene("drip", out_dir / "hero_bridge_drip.png", resolution, samples)
    _build_hero_scene("sealed", out_dir / "hero_bridge_sealed.png", resolution, samples)


def render_illustrations(out_dir: Path, resolution: int, samples: int) -> None:
    """
    Variant (d): Onboarding and Empty-State illustrations in matching Landian style
    (glossy drops, fluid paint brushstrokes, clean Dieter Rams color planes).
    """
    # 1) Onboarding 1: Two Harmonious Profiles (Privat & Arbeit planes + sweeping brushstroke + drop)
    clear_scene()
    configure_cycles(resolution=resolution, samples=samples, transparent=True, view_transform="AgX", exposure=-0.05)
    setup_world("#101924", strength=0.14)
    setup_studio_lighting((0.0, 0.0, 0.2), scale=1.25)
    add_camera(location=(0.12, -4.15, 3.70), target=(0.0, 0.0, 0.06), lens=49.0)

    white_mat = make_architectural_surface_material("OnbWhite", HEX_PRIVAT_WHITE, roughness=0.28, coat_weight=0.16)
    dark_mat = make_architectural_surface_material("OnbMidnight", HEX_MIDNIGHT_BLUE, roughness=0.40, coat_weight=0.12, specular_level=0.24)
    paint_mat = make_landian_paint_material()

    p1 = create_rounded_slab("OnbPrivat", 1.50, 1.80, 0.11, corner_radius=0.22, material=white_mat)
    p1.location = Vector((-0.66, 0.20, -0.05))
    p1.rotation_euler = Euler((math.radians(5), math.radians(-8), math.radians(10)), "XYZ")

    p2 = create_rounded_slab("OnbArbeit", 1.50, 1.80, 0.11, corner_radius=0.22, material=dark_mat)
    p2.location = Vector((0.66, -0.18, 0.08))
    p2.rotation_euler = Euler((math.radians(-4), math.radians(7), math.radians(-8)), "XYZ")

    create_brushstroke_ribbon(
        "OnbStroke1",
        points=[
            (-1.22, -0.60, 0.26, 0.42),
            (-0.52, 0.15, 0.34, 1.12),
            (0.14, 0.36, 0.38, 1.22),
            (0.78, 0.08, 0.34, 0.92),
            (1.26, -0.46, 0.28, 0.34),
        ],
        material=paint_mat,
        thickness=0.105,
    )
    create_landian_drop_assembly(paint_mat, scale=0.60, center=(0.06, 0.14, 0.22), satellite_spread=1.18)
    render_to_file(out_dir / "illus_onboarding_profiles.png")

    # 2) Onboarding 2: Bidirectional Bridge & File Shuttle (arched fluid brushstroke + flying droplets)
    clear_scene()
    configure_cycles(resolution=resolution, samples=samples, transparent=True, view_transform="AgX", exposure=-0.05)
    setup_world("#101924", strength=0.14)
    setup_studio_lighting((0.0, 0.0, 0.25), scale=1.25)
    add_camera(location=(0.0, -4.35, 3.40), target=(0.0, 0.0, 0.14), lens=49.0)

    white_mat = make_architectural_surface_material("BridgeWhite", HEX_PRIVAT_WHITE, roughness=0.28, coat_weight=0.16)
    dark_mat = make_architectural_surface_material("BridgeMidnight", HEX_MIDNIGHT_BLUE, roughness=0.40, coat_weight=0.12, specular_level=0.24)
    paint_mat = make_landian_paint_material()

    left_pad = create_rounded_slab("BridgeLeftPad", 1.30, 1.48, 0.10, corner_radius=0.22, material=white_mat)
    left_pad.location = Vector((-1.00, 0.0, 0.0))
    right_pad = create_rounded_slab("BridgeRightPad", 1.30, 1.48, 0.10, corner_radius=0.22, material=dark_mat)
    right_pad.location = Vector((1.00, 0.0, 0.0))

    create_brushstroke_ribbon(
        "ForwardArc",
        points=[
            (-0.96, 0.18, 0.08, 0.55),
            (-0.44, 0.36, 0.62, 1.20),
            (0.05, 0.40, 0.78, 1.28),
            (0.54, 0.30, 0.56, 1.05),
            (0.96, 0.14, 0.10, 0.50),
        ],
        material=paint_mat,
        thickness=0.105,
    )
    create_brushstroke_ribbon(
        "ReturnArc",
        points=[
            (0.92, -0.22, 0.08, 0.42),
            (0.42, -0.44, 0.38, 0.92),
            (-0.08, -0.46, 0.44, 0.96),
            (-0.54, -0.34, 0.32, 0.80),
            (-0.92, -0.18, 0.08, 0.40),
        ],
        material=make_landian_paint_material("ReturnPaint", HEX_LANDIAN_BLUE_DEEP),
        thickness=0.075,
    )

    for idx, (dx, dy, dz, r, h) in enumerate([
        (-0.22, 0.62, 0.52, 0.12, 0.10),
        (0.32, -0.64, 0.34, 0.11, 0.095),
        (-0.88, 0.08, 0.02, 0.34, 0.15),
        (0.88, -0.04, 0.02, 0.34, 0.15),
    ], start=1):
        d = create_organic_drop_mesh(f"BridgeOrb_{idx}", radius=r, height=h, organic_amount=0.45, material=paint_mat)
        d.location = Vector((dx, dy, dz))

    render_to_file(out_dir / "illus_onboarding_bridge.png")

    # 3) Onboarding 3: Shelter Migration & Fresh Setup
    clear_scene()
    configure_cycles(resolution=resolution, samples=samples, transparent=True, view_transform="AgX", exposure=-0.05)
    setup_world("#101924", strength=0.14)
    setup_studio_lighting((0.0, 0.0, 0.25), scale=1.25)
    add_camera(location=(-0.22, -4.05, 3.45), target=(0.0, 0.0, 0.12), lens=50.0)

    slate_mat = make_architectural_surface_material("MigSlate", "#38495E", roughness=0.42, coat_weight=0.10, specular_level=0.22)
    dark_mat = make_architectural_surface_material("MigMidnight", HEX_MIDNIGHT_BLUE, roughness=0.38, coat_weight=0.12, specular_level=0.24)
    paint_mat = make_landian_paint_material()

    old_plane = create_rounded_slab("OldProfilePlane", 1.72, 1.52, 0.09, corner_radius=0.24, material=slate_mat)
    old_plane.location = Vector((-0.38, 0.24, -0.14))
    old_plane.rotation_euler = Euler((0.0, 0.0, math.radians(8)), "XYZ")

    new_plane = create_rounded_slab("NewLandianPlane", 1.74, 1.54, 0.11, corner_radius=0.24, material=dark_mat)
    new_plane.location = Vector((0.30, -0.16, 0.10))
    new_plane.rotation_euler = Euler((0.0, 0.0, math.radians(-6)), "XYZ")

    create_brushstroke_ribbon(
        "MigrationStroke",
        points=[
            (-0.92, 0.56, -0.04, 0.42),
            (-0.34, 0.36, 0.22, 0.95),
            (0.12, 0.04, 0.42, 1.15),
            (0.46, -0.22, 0.24, 0.72),
        ],
        material=paint_mat,
        thickness=0.095,
    )
    create_landian_drop_assembly(paint_mat, scale=0.70, center=(0.28, -0.14, 0.12), satellite_spread=1.15)
    render_to_file(out_dir / "illus_onboarding_migration.png")

    # 4) Empty-State Illustration: Minimal Dieter Rams serenity
    clear_scene()
    configure_cycles(resolution=resolution, samples=samples, transparent=True, view_transform="AgX", exposure=-0.05)
    setup_world("#101924", strength=0.14)
    setup_studio_lighting((0.0, 0.0, 0.14), scale=1.15)
    add_camera(location=(0.0, -3.55, 3.65), target=(0.0, 0.0, 0.04), lens=54.0)

    white_mat = make_architectural_surface_material("EmptyPlane", HEX_PRIVAT_WHITE, roughness=0.30, coat_weight=0.14)
    muted_mat = make_architectural_surface_material("EmptyStrokeMuted", "#8FA3B8", roughness=0.38, coat_weight=0.10)
    paint_mat = make_landian_paint_material()

    calm_plane = create_rounded_slab("EmptyCalmPlate", 2.20, 1.62, 0.09, corner_radius=0.28, material=white_mat)
    calm_plane.location = Vector((0.0, 0.0, -0.02))
    calm_plane.rotation_euler = Euler((0.0, 0.0, math.radians(-5)), "XYZ")

    create_brushstroke_ribbon(
        "EmptySubtleArc",
        points=[
            (-0.90, -0.32, 0.05, 0.35),
            (-0.28, 0.24, 0.07, 0.90),
            (0.42, 0.28, 0.07, 0.78),
            (0.92, -0.14, 0.05, 0.28),
        ],
        material=muted_mat,
        thickness=0.065,
    )

    main_empty = create_organic_drop_mesh("EmptySingleDrop", radius=0.44, height=0.24, organic_amount=0.65, material=paint_mat)
    main_empty.location = Vector((0.04, 0.04, 0.0))
    for i, (dx, dy, dr, dh) in enumerate([(0.56, 0.36, 0.082, 0.078), (-0.48, -0.28, 0.065, 0.064)], start=1):
        sub = create_organic_drop_mesh(f"EmptyTinyDrop_{i}", radius=dr, height=dh, organic_amount=0.2, material=paint_mat)
        sub.location = Vector((dx, dy, 0.0))

    render_to_file(out_dir / "illus_empty_state.png")


def render_splash_sequence(out_dir: Path, resolution: int, samples: int, frames: int = 8) -> None:
    """
    Variant (e): Splash-Screen burst sequence ('Klecks, der aufplatzt'), 8 keyframes
    progressing smoothly from a taut droplet bead -> impact expansion -> full Landian splash.
    """
    splash_dir = out_dir / "splash"
    splash_dir.mkdir(parents=True, exist_ok=True)
    seq_samples = max(32, samples // 2)

    for frame_idx in range(frames):
        t = frame_idx / (frames - 1)
        ease_out = 1.0 - (1.0 - t) ** 3
        overshoot = 1.0 + 0.08 * math.sin(math.pi * max(0.0, (t - 0.35) / 0.65)) if t > 0.35 else 1.0

        clear_scene()
        configure_cycles(resolution=resolution, samples=seq_samples, transparent=True, view_transform="AgX", exposure=-0.10)
        setup_world("#101924", strength=0.14)
        setup_studio_lighting((0.0, 0.0, 0.14), scale=1.0)
        add_camera(location=(0.0, -0.50, 3.65), target=(0.0, 0.0, 0.06), ortho=True, ortho_scale=3.45)

        paint_mat = make_landian_paint_material()

        main_radius = (0.20 + 0.56 * ease_out) * overshoot
        main_height = 0.52 - 0.18 * ease_out
        organic_amount = max(0.0, (t - 0.12) / 0.88)

        if t < 0.25:
            sat_spread = 0.25
            sat_scale = 0.0
        else:
            st = (t - 0.25) / 0.75
            sat_ease = 1.0 - (1.0 - st) ** 2.4
            sat_spread = 0.42 + 0.58 * sat_ease
            sat_scale = min(1.0, sat_ease * 1.08)

        create_landian_drop_assembly(
            paint_mat,
            scale=1.0,
            organic_amount=organic_amount,
            satellite_spread=sat_spread,
            satellite_scale=sat_scale,
            main_radius=main_radius,
            main_height=main_height,
        )
        render_to_file(splash_dir / f"splash_burst_{frame_idx + 1:02d}.png")


# ---------------------------------------------------------------------------
# Main Entrypoint
# ---------------------------------------------------------------------------
def parse_args() -> argparse.Namespace:
    argv = sys.argv
    if "--" in argv:
        argv = argv[argv.index("--") + 1 :]
    else:
        argv = []

    parser = argparse.ArgumentParser(description="Render Landian 3D design assets via Blender Cycles.")
    parser.add_argument("--resolution", type=int, default=1024, help="Output PNG size in pixels (default: 1024)")
    parser.add_argument("--samples", type=int, default=64, help="Cycles samples per pixel (default: 64)")
    parser.add_argument(
        "--only",
        nargs="+",
        choices=["icons", "badge", "hero", "illustrations", "splash"],
        default=None,
        help="Optional subset of asset groups to render",
    )
    return parser.parse_args(argv)


def main() -> None:
    args = parse_args()
    repo_root = find_repo_root()
    out_dir = repo_root / "design" / "renders"
    out_dir.mkdir(parents=True, exist_ok=True)

    groups = set(args.only) if args.only else {"icons", "badge", "hero", "illustrations", "splash"}
    print(f"[landian-render] Blender {bpy.app.version_string} | Output: {out_dir} | Res: {args.resolution}px | Samples: {args.samples}")

    if "icons" in groups:
        render_app_icons(out_dir, args.resolution, args.samples)
    if "badge" in groups:
        render_badge(out_dir, args.resolution, args.samples)
    if "hero" in groups:
        render_heroes(out_dir, args.resolution, args.samples)
    if "illustrations" in groups:
        render_illustrations(out_dir, args.resolution, args.samples)
    if "splash" in groups:
        render_splash_sequence(out_dir, args.resolution, args.samples)

    print("[landian-render] All requested assets rendered successfully.")


if __name__ == "__main__":
    main()
