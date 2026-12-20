#version 330
#extension GL_ARB_separate_shader_objects : require
#CreateConstant

// 26.4 uses a single unlit shader for GUI and see-through text. Keep the GUI hook for legacy consumers.
#if SHADER_VERSION >= 5 && !defined(AFFECTED_BY_FOG_AND_LIGHT)
#define IS_GUI
#endif

// Preserve the full environment when another compiler uses this template.
#ifndef GLYPH_SHADER_PROPERTIES
#define GLYPH_SHADER_PROPERTIES 7
#endif
#ifndef GLYPH_STATIC_SCALE
#define GLYPH_STATIC_SCALE 1
#endif

#if GLYPH_SHADER_PROPERTIES != 0 || GLYPH_STATIC_SCALE
#include <minecraft:globals.glsl>
#endif

#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)
#include <minecraft:fog.glsl>
#include <minecraft:sample_lightmap.glsl>
#endif

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;
layout(location = 2) in vec2 UV0;
#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)
layout(location = 3) in ivec2 UV2;
#endif

#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)
uniform sampler2D Sampler2;
layout(location = 0) out float sphericalVertexDistance;
layout(location = 1) out float cylindricalVertexDistance;
#endif

layout(location = 2) out vec4 vertexColor;
layout(location = 3) out vec2 texCoord0;

bool range(float value, float low, float high) { return value >= low && value <= high; }
bool range(vec3 value, vec3 low, vec3 high) { return all(greaterThanEqual(value, low)) && all(lessThanEqual(value, high)); }
#GlyphDeclarations
#GenerateOtherDefinedMethod
void main() {
    #GlyphVertexBegin
    vec3 pos = Position;
    bool glyph = false;
    vec2 ui = ceil(2 / vec2(ProjMat[0][0], -ProjMat[1][1]));
#if GLYPH_STATIC_SCALE
    vec2 uiScreen = ui / ScreenSize;
#endif
    vec3 color = Color.xyz;
    vertexColor = Color;
    if (pos.y >= ui.y && ProjMat[3].x == -1) {
        int bit = int(pos.y) >> HEIGHT_BIT;

        if (((bit >> MAX_BIT) & 1) == 1) {

            int id = bit - (1 << MAX_BIT);
            if (id >= 1 && id <= LAYOUT_COUNT) {
            glyph = true;

            pos.x -= 0.5 * ui.x;
            pos.y -= (bit << HEIGHT_BIT) + ADD_OFFSET + DEFAULT_OFFSET;

            float xGui = 0;
            float yGui = 0;
            float layer = 0;
            float opacity = 1;
            bool outline = false;
            int property = 0;

            switch (id) {
                #CreateLayout
            }

            vertexColor = Color * vec4(1, 1, 1, opacity);


            //Wave
#if (GLYPH_SHADER_PROPERTIES & 1) != 0
            if ((property & 1) > 0) {
                pos.y += 4 * sin((GameTime * 1200 + pos.x / ui.x) * 3.1415 * 2);
            }
#endif
            //Rainbow
#if (GLYPH_SHADER_PROPERTIES & 2) != 0
            if ((property & 2) > 0) {
                int hash = int(pos.x) * int(pos.y);
                float time = GameTime * 1200;
                hash = 31 * (hash + int(vertexColor.x + time));
                float r = float(hash % 224 + 32) / 255;
                hash = 31 * (hash + int(vertexColor.y + time));
                float g = float(hash % 224 + 32) / 255;
                hash = 31 * (hash + int(vertexColor.z + time));
                float b = float(hash % 224 + 32) / 255;
                float maxValue = max(max(r, g), b);
                vertexColor = vec4(pow(r / maxValue, 3), pow(g / maxValue, 3), pow(b / maxValue, 3), vertexColor.w);
            }
#endif
            //Tiny rainbow
#if (GLYPH_SHADER_PROPERTIES & 4) != 0
            if ((property & 4) > 0) {
                int hash = int(pos.x) * int(pos.y);
                float time = GameTime * 1200;
                hash = 31 * (hash + int(vertexColor.x + time));
                float r = vertexColor.x + float(hash % 64) / 255;
                hash = 31 * (hash + int(vertexColor.y + time));
                float g = vertexColor.y + float(hash % 64) / 255;
                hash = 31 * (hash + int(vertexColor.z + time));
                float b = vertexColor.z + float(hash % 64) / 255;
                vertexColor = vec4(r, g, b, vertexColor.w);
            }
#endif

            pos.x += xGui;
            pos.y += yGui;
            pos.z += layer;
            }

        }
    } else {
//HideExp        vec3 exp = vec3(128.0, 255.0, 32.0);
//HideExp        if (ProjMat[3].x == -1 && range(pos.y, ui.y - 60, ui.y - 20) && range(pos.x, ui.x / 2 - 60, ui.x / 2 + 60) && (range(color, exp / 256, exp / 254) || color == vec3(0))) {
//HideExp            vertexColor = vec4(0);
//HideExp        }
    }
#if !defined(IS_GUI) && !defined(IS_SEE_THROUGH)
    // Preserve the vanilla world-text lightmap; HUD glyphs use their configured color.
    if (!glyph) vertexColor *= sample_lightmap(Sampler2, UV2);
    sphericalVertexDistance = fog_spherical_distance(pos);
    cylindricalVertexDistance = fog_cylindrical_distance(pos);
#endif
    #GenerateOtherMainMethod
    texCoord0 = UV0;
    gl_Position = ProjMat * ModelViewMat * vec4(pos, 1.0);
    #GlyphVertexEnd
}
