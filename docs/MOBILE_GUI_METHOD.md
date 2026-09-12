# Mobile GUI Custom Rendering Architecture & Archive

This document archives the technical design, shader implementations, mathematical models, and integration details of the custom OpenGL 3.3+ rendering pipeline from the Mobile client (`/home/kaity/Downloads/mobile.zip`), now implemented directly in the Respect client.

---

## Table of Contents
1. [Overview & Architecture](#1-overview--architecture)
2. [Instanced Quad Rendering Pipeline](#2-instanced-quad-rendering-pipeline)
3. [UBO Camera Projection System](#3-ubo-camera-projection-system)
4. [Shader Subsystems](#4-shader-subsystems)
   - [Signed Distance Field (SDF) Rounded Rectangles](#41-sdf-rounded-rectangles)
   - [Liquid Glass & Chromatic Dispersion](#42-liquid-glass--chromatic-dispersion)
   - [Dual Kawase Blur Pipeline](#43-dual-kawase-blur-pipeline)
   - [GPU Procedural Color Sliders](#44-gpu-procedural-color-sliders)
   - [SDF Font & Icon Rendering](#45-sdf-font--icon-rendering)
5. [Respect Integration](#5-respect-integration)
   - [MobileDraw2D & MobileRenderer2D](#51-mobiledraw2d--mobilerenderer2d)
   - [ClickGUI Liquid Glass & Dual Kawase Integration](#52-clickgui-liquid-glass--dual-kawase-integration)
6. [Module Updates](#6-module-updates)
   - [AutoMace Target Priority](#61-automace-target-priority)
   - [AimAssist Head Aimpoint](#62-aimassist-head-aimpoint)
   - [Human-Readable Module Descriptions](#63-human-readable-module-descriptions)

---

## 1. Overview & Architecture

Mobile replaced Minecraft's legacy immediate-mode and vertex consumer rendering with a modern, high-performance GPU instanced batching pipeline.

### Core Principles:
- **Zero CPU Vertex Manipulation for Quad Geometry**: Static unit quad vertex array `[0..1, 0..1]` bound once in a VAO (`GL_TRIANGLE_STRIP`). All position, sizing, color, radii, and outline attributes are streamed via instanced vertex attributes (`glVertexAttribDivisor(index, 1)`).
- **Uniform Buffer Object (UBO) for Projection Matrix**: Uses `layout (std140) uniform Camera { mat4 projection; };` bound to uniform block binding point **7**. This allows zero uniform upload overhead when switching between shaders in the same frame.
- **Hardware SDF (Signed Distance Fields)**: Anti-aliased geometry calculated in fragment shaders using standard Euclidean distance calculations and derivative functions (`fwidth()`), eliminating jagged edges regardless of display scale.
- **Dual Kawase Downsample/Upsample Pyramid**: Multi-pass FBO blur pipeline achieving high-radius Gaussian-quality blur in $O(N)$ texture fetches instead of $O(N^2)$.

---

## 2. Instanced Quad Rendering Pipeline

The instanced quad pipeline is managed by `MobileInstancedShader` and `MobileAttributeBuilder`.

### Geometry Setup
- **VAO & VBO**: A single static VBO stores 4 vertices forming a unit square `(0,0)`, `(0,1)`, `(1,0)`, `(1,1)`.
- **Instance VBO**: Dynamic buffer containing per-instance parameters (`vec4 rect`, `vec4 color`, etc.).
- **Drawing Call**: `glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, 4, instanceCount)` renders up to thousands of quads in a single draw call.

```
       (0, 1) +---------+ (1, 1)
              | \       |
              |   \     |  Unit Quad (4 vertices, GL_TRIANGLE_STRIP)
              |     \   |  Instance attributes stretch & transform per quad
       (0, 0) +---------+ (1, 0)
```

### Attribute Layout (`MobileAttributeBuilder`)
The attribute builder allocates float/vector attributes and automatically calls `glVertexAttribDivisor(attribIndex, 1)`:
- `rect` (Attribute 1): `vec4(x, y, width, height)`
- Per-shader attributes (e.g. `radii`, `color`, `outlineColor`, etc.)

---

## 3. UBO Camera Projection System

All shaders in Mobile share the camera uniform buffer:

```glsl
layout (std140) uniform Camera {
    mat4 projection;
};
```

- **Binding Point**: 7 (`GL_UNIFORM_BUFFER`)
- **Buffer Setup**: `glGenBuffers()`, `glBindBuffer(GL_UNIFORM_BUFFER, ubo)`, `glBufferData(GL_UNIFORM_BUFFER, 64, GL_DYNAMIC_DRAW)`.
- **Binding to Shader**: `glUniformBlockBinding(program, blockIndex, 7)`.
- **Global Context Activation**: `glBindBufferBase(GL_UNIFORM_BUFFER, 7, ubo)`.
- When Minecraft updates its orthographic projection (window resize or GUI scale change), `MobileDraw2D.updateProjection(matrix)` uploads the 64-byte `float[16]` matrix directly to the UBO once.

---

## 4. Shader Subsystems

### 4.1 SDF Rounded Rectangles (`rect.vert`, `rect.frag`)
Renders rounded rectangles with independent per-corner radii (`vec4(topLeft, topRight, bottomRight, bottomLeft)`), borders/outlines, and linear gradients.

#### Fragment Distance Function:
For a point $P = (X, Y)$ relative to the rectangle center and half-size $B = (W/2, H/2)$:
1. Select corner radius $R$ based on quadrant (`P.x > 0 ? (P.y > 0 ? radii.y : radii.z) : (P.y > 0 ? radii.x : radii.w)`).
2. Calculate distance vector $Q = |P| - B + R$.
3. Compute signed distance:
   $$d = \min(\max(Q.x, Q.y), 0.0) + \|\max(Q, 0.0)\| - R$$
4. Anti-alias using `smoothstep(0.5, -0.5, d / fwidth(d))` or half-pixel epsilon.

---

### 4.2 Liquid Glass & Chromatic Dispersion (`liquid_glass.frag`)
Simulates translucent frosted glass with edge refraction, chromatic dispersion (RGB channel splitting), and Fresnel rim lighting.

#### Mathematical Process:
1. **Normal Vector Estimation**:
   The gradient of the SDF shape is computed to form a 2D surface normal $\mathbf{N} = (N_x, N_y)$.
2. **Refraction Offset**:
   Refracted UV coordinate is offset proportional to the surface normal and distortion parameter:
   $$\Delta UV = \mathbf{N} \times \text{distortion}$$
3. **Chromatic Dispersion**:
   Samples the Dual Kawase blurred background texture (`blurTex`) across separate color channels with wavelength offsets:
   $$R = \text{texture}(\text{blurTex}, UV + \Delta UV \cdot (1.0 + \text{chromaticSpread})).r$$
   $$G = \text{texture}(\text{blurTex}, UV + \Delta UV).g$$
   $$B = \text{texture}(\text{blurTex}, UV + \Delta UV \cdot (1.0 - \text{chromaticSpread})).b$$
4. **Fresnel Edge Rim**:
   Calculates an edge intensity:
   $$\text{Rim} = (1.0 - \text{clamp}(d / \text{rimWidth}, 0.0, 1.0))^{\text{rimPower}}$$
   Blends `rimColor * Rim` on top of the refracted color.

---

### 4.3 Dual Kawase Blur Pipeline (`MobileBlur.java`, `blur.frag`)
Dual Kawase achieves Gaussian-equivalent blur with extreme efficiency by downsampling through an FBO pyramid with an offset kernel, then upsampling back to screen resolution.

```
Downsample: [FBO 0 (1/1)] -> [FBO 1 (1/2)] -> [FBO 2 (1/4)] -> [FBO 3 (1/8)]
                                                                    |
Upsample:   [FBO 0 (1/1)] <- [FBO 1 (1/2)] <- [FBO 2 (1/4)] <-------+
```

- **Downsample Pass**: 5-tap cross sample:
  $$C = 4 \times \text{Center} + \sum \text{Corners}(\pm 0.5 \times \text{offset})$$
- **Upsample Pass**: 8-tap tent filter:
  $$C = 2 \times \text{EdgeCenters} + 1 \times \text{Corners}$$
- **Texture Binding**: The final blurred FBO texture is bound to texture unit 1 (`blurTex`) for `liquid_glass.frag`.

---

### 4.4 GPU Procedural Color Sliders
Eliminates procedural CPU image generation for color pickers:
- **`sb_picker.frag`**: Computes $H \times S \times V \to \text{RGB}$ in real-time across a 2D quad based on input Hue.
- **`hue_slider.frag`**: Interpolates the 6 hue sectors (`6.0 * UV.x`) generating the full rainbow spectrum.
- **`alpha_slider.frag`**: Renders a procedural checkerboard background blended with linear alpha gradient.

---

### 4.5 SDF Font & Icon Rendering (`sdf_font.vert`, `sdf_font.frag`)
- Signed Distance Field font atlas with Lucide icon font and Inter/Aptos typography.
- Fragment shader samples the distance field value and computes smooth edges using `fwidth()` for crisp text at arbitrary GUI scales.

---

## 5. Respect Integration

The Mobile rendering architecture is integrated into the Respect client through the following components:

### 5.1 MobileDraw2D & MobileRenderer2D
- Package: `kat.respect.b2.render.mobile`
- [MobileDraw2D.java](file:///home/kaity/respect/src/main/java/kat/respect/b2/render/mobile/MobileDraw2D.java): Core singleton managing shaders, the camera UBO, scissor clipping stack, and draw batch execution.
- [MobileRenderer2D.java](file:///home/kaity/respect/src/main/java/kat/respect/b2/render/mobile/MobileRenderer2D.java): Implements `IRenderer2D`, seamlessly routing `rect()`, `roundedRect()`, `circle()`, `gradient()`, `scissor()`, and `liquidGlass()` to Mobile shaders.
- [Renderer2D.java](file:///home/kaity/respect/src/main/java/kat/respect/b2/render/Renderer2D.java): Added `Renderer2D.getMobileRenderer()` and dynamic engine switching via `"Mobile (Shaders)"`.

### 5.2 ClickGUI Liquid Glass & Dual Kawase Integration
- [ClickGuiSettings.java](file:///home/kaity/respect/src/main/java/kat/respect/b2/bridge/ClickGuiSettings.java):
  - `renderEngine`: Added `"Mobile (Shaders)"`.
  - `background`: Added `"Liquid Glass"`.
  - `mode`: Added `"Glass"`.
- [ClickGuiScreen.java](file:///home/kaity/respect/src/main/java/kat/respect/b2/gui/ClickGuiScreen.java):
  - Automatically invokes `MobileBlur.renderBlur()` during the render tick if `"Mobile (Shaders)"` or `"Liquid Glass"` is selected.
  - Draws full-screen liquid glass refraction over the game scene.
- [CategoryPanel.java](file:///home/kaity/respect/src/main/java/kat/respect/b2/gui/CategoryPanel.java) & [PanelModeGui.java](file:///home/kaity/respect/src/main/java/kat/respect/b2/gui/PanelModeGui.java):
  - Renders panels with frosted liquid glass and chromatic aberration borders when in Glass mode.

---

## 6. Module Updates

### 6.1 AutoMace Target Priority
- File: [AutoMace.java](file:///home/kaity/respect/modules/src/main/java/kat/respect/b2/module/modules/combat/AutoMace.java) & [AutoMaceTargeting.java](file:///home/kaity/respect/modules/src/main/java/kat/respect/b2/module/modules/combat/automace/AutoMaceTargeting.java)
- **Feature**: Added configurable `PriorityMode targetPriority`:
  - `DISTANCE`: Targets closest entity to player.
  - `LOWEST_HP`: Targets lowest health entity in range (kill-securing).
  - `HIGHEST_HP`: Targets highest health entity (tank breaking).

### 6.2 AimAssist Head Aimpoint
- File: [AimAssist.java](file:///home/kaity/respect/modules/src/main/java/kat/respect/b2/module/modules/combat/AimAssist.java)
- **Feature**: Added configurable `AimPoint aimPoint`:
  - `HEAD`: Smoothly aims at the entity's head/eyes (`target.getY() + target.getEyeHeight()`).
  - `CHEST`: Aims at torso center (`target.getY() + target.getEyeHeight() * 0.65`).
  - `FEET`: Aims at base position (`target.getY() + 0.15`).

### 6.3 Human-Readable Module Descriptions
All 56+ module descriptions were rewritten from technical jargon into natural, accessible terms. Highlights:
- `KillAura`: *"attack enemy that come close"*
- `AutoMace`: *"killaura but for mace"*
- `AimAssist`: *"helps you aim at enemies smoothly"*
- `TriggerBot`: *"attacks automatically when your crosshair is over someone"*
- `Criticals`: *"makes every hit do jump critical damage"*
- `Velocity`: *"stop or reduce getting knocked back when hit"*
- `NoSlow`: *"stop slowing down when using items or walking in webs"*
- `Fly`: *"fly in the air like creative mode"*
- `Speed`: *"makes you move and sprint much faster"*
- `Scaffold`: *"places blocks under your feet while you walk"*
- `ChestStealer`: *"takes everything out of chests instantly"*
- `AutoArmor`: *"puts on the best armor in your inventory automatically"*
