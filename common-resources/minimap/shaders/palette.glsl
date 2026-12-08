// Glyph minimap: RGB of the 16 map palette entries used as header digits. Must match
// MapCodec.DIGIT_RGB (checked against the server's MapColor table when the minimap starts).
#ifndef MM_PALETTE_GUARD
#define MM_PALETTE_GUARD
const ivec3 MM_DIGIT_RGB[16] = ivec3[](
    ivec3(255, 255, 255), ivec3(19, 11, 8),     ivec3(64, 64, 255),   ivec3(255, 0, 0),
    ivec3(127, 204, 25),  ivec3(208, 109, 142), ivec3(92, 219, 213),  ivec3(48, 115, 112),
    ivec3(250, 238, 77),  ivec3(137, 70, 31),   ivec3(0, 217, 58),    ivec3(0, 124, 0),
    ivec3(125, 53, 152),  ivec3(160, 160, 255), ivec3(216, 127, 51),  ivec3(127, 167, 150)
);
#endif
