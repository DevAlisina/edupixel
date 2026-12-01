# EduPixel branding assets

The PNG exports are shared, platform-independent assets. The original
transparent and blue-background variants are retained in `png/transparent`
and `png/blue`, respectively, at widths 48, 192, 256, 512 and 1024 pixels.
The blue 192-pixel export is stored once at `public/branding/edupixel.png`
for the shared web interface and is included in the runtime public tree.
Transparent exports retain the intrinsic aspect ratio of the mark.

Use the smallest appropriate PNG for raster interfaces, the SVG in
`windows/branding/EduPixel.svg` for scalable artwork, and the existing
multi-resolution ICO in `windows/branding/EduPixel.ico` for Windows icons.
The Windows resource files and updater-specific PNG remain in their
existing locations. The shared PNG catalog is not included in runtime
packages unless explicitly selected by a consumer.
