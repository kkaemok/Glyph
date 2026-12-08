#ifdef VULKAN
layout(location = 10) out vec2 tcPortraitUV;
layout(location = 11) flat out ivec3 tcPortraitCode;
layout(location = 12) flat out ivec4 tcGearData;
layout(location = 13) flat out ivec2 tcCatalogOrigin;
#ifdef IS_GUI
uniform sampler2D Sampler0;
const vec2 TC_PORTRAIT_OFFSET=vec2(34.,48.);
const vec2 TC_PORTRAIT_SIZE=vec2(176.,171.);
#endif
#endif
