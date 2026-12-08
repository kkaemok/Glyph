// Glyph minimap: fixed protocol constants (GLYPH_MINIMAP.md, "Shader contract").
#ifndef MM_CONFIG_GUARD
#define MM_CONFIG_GUARD
#define MM_CAM_SIGN (-1.0)      // camera = CameraBlockPos + MM_CAM_SIGN * CameraOffset
#define MM_DEPTH 0.9999         // NDC depth of the minimap (26.3 uses reversed depth: larger is nearer)
#define MM_HEADER_VERSION 2
#define MM_SELF_ICON 4
const ivec3 MM_MARKER_MAGIC = ivec3(233, 17, 201);
#endif
