// Dongwon minimap: fragment main body. Original code (Phase 1).
// Inserted in main() of text.fsh after `color` is computed and before the alpha test.
if (mmA.x == 1) {
    color = mm_shade_map();
} else if (mmA.x == 2) {
    if ((mmA.y & 2) != 0) {
        color = mm_shade_self();
        if (color.a < 0.5) discard;
    } else {
        ivec2 mmT = ivec2(floor(texCoord0 * vec2(textureSize(Sampler0, 0))));
        if (mmT.y == mmB.y) discard;                       // the sprite's data row is never drawn
        color = texture(Sampler0, texCoord0);
        if ((mmA.y & 1) != 0) color.rgb *= 0.7;            // off-map markers are dimmed
    }
}
