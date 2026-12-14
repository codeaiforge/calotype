# App icon

The amber shutter ring of the viewfinder (the steadiness arc, ADR-0040) drawn as a **C** around a
lens: the brand's canvas, accent and paper tokens (`shared/ui` `Tokens.kt`), nothing else.

- Source: [app-icon.svg](app-icon.svg), 108 × 108 units, the adaptive-icon canvas. The launcher
  shows the inner 72 × 72 under its mask; everything that matters sits inside the 66-unit safe circle.
- Android: `app/src/main/res/drawable/ic_launcher_{background,foreground,monochrome}.xml` and
  `mipmap-anydpi/ic_launcher.xml`, the same paths and gradients as the SVG (gradients converted to
  absolute coordinates). The monochrome layer is the ring and the lens, for themed icons.
- Play Store: [app-icon-512.png](app-icon-512.png), the full square rendered from the SVG
  (`inkscape app-icon.svg -w 512 -h 512 -o app-icon-512.png`); Play applies its own mask.

| Element | Colour |
|---|---|
| Background | radial `#2A2A30` → `#151518` → `#0B0B0C` (canvas tokens) |
| Ring | `#FFD166` → `#FFB020` (accent) → `#E07B00`, 8 units wide, gap to the right |
| Lens | `#34343C` → `#050506`, rim `#4A4A52`, amber coating reflection |
| Glint | `#F2EFE6` (paper) |
