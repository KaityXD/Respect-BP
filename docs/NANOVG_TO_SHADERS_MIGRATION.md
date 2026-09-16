# Architecture Roadmap: Complete Migration from NanoVG to GLSL Shaders

> **NOTE FOR THE NEXT AI AGENT / DEVELOPER**:
> This document details the exact plan and architectural steps to completely remove LWJGL NanoVG and move 100% of 2D GUI and HUD rendering to the custom GLSL shader pipeline (`MobileDraw2D` / `MobileRenderer2D`).

---

## 1. Executive Summary & Objectives

Currently, Respect v2 supports three 2D render backends via [`kat.respect.b2.render.Renderer2D`](file:///home/kaity/respect/src/main/java/kat/respect/b2/render/Renderer2D.java):
1. **NanoVG (GL)**: Uses LWJGL 3.4.1 NanoVG bindings (`org.lwjgl:lwjgl-nanovg`) and native shared libraries (`.dll`, `.so`, `.dylib`).
2. **Mobile (Shaders)**: Custom OpenGL 3.3+ instanced quad rendering with SDF rounded rects, liquid glass, Dual Kawase blur, and UBO projection.
3. **Blaze3D (Vulkan)**: Vanilla fallback.

### Why Ditch NanoVG?
- **Native Dependency Bloat**: Bundling native binaries for Windows, Linux, and macOS adds several megabytes to the client jar and per-session encrypted modules.
- **Driver Flakiness & Crashes**: NanoVG relies on legacy framebuffer and stencil buffers which can fail or cause driver kernel panics on certain Wayland/Mesa/Apple Silicon drivers.
- **Duplicate Maintenance**: ClickGUI components currently maintain duplicate rendering code (`render(...)` and `renderNanoVG(...)`).
- **Shader Pipeline Maturity**: The custom shader pipeline (`MobileDraw2D` / `MobileRenderer2D`) already provides higher fidelity visuals (true SDF anti-aliasing, liquid glass refraction, chromatic dispersion, and faster dual-kawase blur) with zero native C dependencies.

---

## 2. Complete Inventory of NanoVG References in Codebase

### A. Dependencies & Build Scripts
1. **`build.gradle`**:
   - Lines 37-44:
     ```groovy
     implementation "org.lwjgl:lwjgl-nanovg:3.4.1"
     include "org.lwjgl:lwjgl-nanovg:3.4.1"
     implementation "org.lwjgl:lwjgl-nanovg:3.4.1:natives-windows"
     include "org.lwjgl:lwjgl-nanovg:3.4.1:natives-windows"
     implementation "org.lwjgl:lwjgl-nanovg:3.4.1:natives-linux"
     include "org.lwjgl:lwjgl-nanovg:3.4.1:natives-linux"
     implementation "org.lwjgl:lwjgl-nanovg:3.4.1:natives-macos"
     include "org.lwjgl:lwjgl-nanovg:3.4.1:natives-macos"
     ```
   - Line 326: `'--exclude', 'kat/respect/b2/nanovg/'`
2. **`modules/build.gradle`**:
   - Line 19: `compileOnly "org.lwjgl:lwjgl-nanovg:3.4.1"`
3. **`proguard.pro`**:
   - Line 26: `-keep class kat.respect.b2.nanovg.** { *; }`

### B. Core NanoVG Engine Package (`src/main/java/kat/respect/b2/nanovg/`)
- `NanoVGFrame.java`: Manages NVG context frames (`nvgBeginFrame`, `nvgEndFrame`).
- `NanoVGService.java`: Initializes and destroys NVG OpenGL 3 context (`NanoVGGL3.nvgCreate`).
- `NanoVGState.java`: Tracks context creation state and fonts.

### C. Renderer Backend (`src/main/java/kat/respect/b2/render/`)
- `Renderer2D.java`:
  - `NANOVG` instance.
  - Methods: `isForceNanoVG()`, `isDirectGlActive()`, `isNanoVGActive()`, `getNanoVG()`.
- `NanoVGRenderer2D.java`: Implementation of `IRenderer2D` using NanoVG calls.

### D. Mixin Hooks (`src/main/java/kat/respect/b2/mixin/`)
- `WindowMixin.java`:
  - Lines 24-43: Injects into `render` / `swapBuffers` to call `gui.renderNanoVG()` and `NanoVGFrame.render(...)` for `OverlayRenderEvent`.

### E. ClickGUI Components (`src/main/java/kat/respect/b2/gui/`)
- `SettingComponent.java`:
  - Contains `public abstract void renderNanoVG(long vg, NVGColor col, NVGPaint paint, ...);`
- `PanelModeGui.java`:
  - Contains extensive `renderNanoVG(...)` methods using NanoVG paths and paints.
- `ClickGuiScreen.java`:
  - Dispatches `renderNanoVG` calls to windows and components.

---

## 3. Step-by-Step Migration Plan for the Next Agent

### Step 1: Promote Shader Pipeline as the Primary `IRenderer2D`
In [`kat.respect.b2.render.Renderer2D`](file:///home/kaity/respect/src/main/java/kat/respect/b2/render/Renderer2D.java):
1. Rename or alias `MobileRenderer2D` to `ShaderRenderer2D` (or keep `MobileRenderer2D` as default).
2. Change `Renderer2D.get()` so that it defaults directly to the shader renderer:
   ```java
   public static IRenderer2D get() {
       if (isForceVulkan()) {
           return BLAZE3D;
       }
       return SHADER; // MobileRenderer2D
   }
   ```
3. Deprecate and remove `isNanoVGActive()`, returning `false` or replacing calls with `isShaderActive()`.

### Step 2: Remove `renderNanoVG` from ClickGUI
In [`kat.respect.b2.gui`](file:///home/kaity/respect/src/main/java/kat/respect/b2/gui):
1. In `SettingComponent.java`:
   - Remove abstract method `renderNanoVG(...)` and LWJGL NanoVG imports (`NVGColor`, `NVGPaint`).
   - Remove overrides across all setting component implementations (Sliders, Booleans, Enums, Colors, Keybinds).
2. In `PanelModeGui.java`:
   - Delete the duplicate `renderNanoVG(...)` paths.
   - Route all panel drawing (headers, titles, frames, category icons, drop shadows) through `IRenderer2D` (`Renderer2D.get()`), which maps directly to `MobileDraw2D` rounded rects and liquid glass effects.
3. In `ClickGuiScreen.java`:
   - Remove `renderNanoVG()` method and `isNanoVGActive()` checks.

### Step 3: Clean up `WindowMixin.java`
In [`kat.respect.b2.mixin.WindowMixin`](file:///home/kaity/respect/src/main/java/kat/respect/b2/mixin/WindowMixin.java):
1. Remove `respectB2$renderNanoVG` injection (lines 24-43).
2. The custom shader pipeline renders in standard Minecraft render passes (`Render2DEvent` / `Render3DEvent`) without needing raw GLFW buffer swap interception.

### Step 4: Delete NanoVG Source Files
Remove:
- `src/main/java/kat/respect/b2/nanovg/` (entire package)
- `src/main/java/kat/respect/b2/render/NanoVGRenderer2D.java`

### Step 5: Clean Build Files & ProGuard
1. In `build.gradle`:
   - Remove lines 37-44 (`org.lwjgl:lwjgl-nanovg` and its natives for windows, linux, macos).
   - Remove `'--exclude', 'kat/respect/b2/nanovg/'` from proguard tasks.
2. In `modules/build.gradle`:
   - Remove `compileOnly "org.lwjgl:lwjgl-nanovg:3.4.1"`.
3. In `proguard.pro`:
   - Remove `-keep class kat.respect.b2.nanovg.** { *; }`.

### Step 6: Text and Font Handling
- When NanoVG is removed, font rendering should use:
  1. Primary: Minecraft's high-performance `Font` / `GuiGraphicsExtractor` text batching (which already uses native glyph atlases).
  2. Optional / Next Stage: A lightweight single-file MSDF (Multi-channel Signed Distance Field) font shader in `kat.respect.b2.render.mobile` if custom TTF fonts without Minecraft Font engine are desired.

---

## 4. Verification & Testing Checklist for Migration
- [ ] Run `./gradlew compileJava :modules:compileJava` to ensure zero compilation errors without NanoVG on classpath.
- [ ] Run `./gradlew build` to verify ProGuard obfuscation passes without NanoVG exclusions.
- [ ] Launch game in `--dev` or `--self-contained` mode.
- [ ] Open ClickGUI (RShift) and verify all panels, sliders, color pickers, and liquid glass blur render smoothly via GLSL shaders.
- [ ] Check HUD elements and module overlays on screen.
