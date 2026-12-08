#ifdef VULKAN
tcPortraitCode=ivec3(0);
tcGearData=ivec4(0);
tcCatalogOrigin=ivec2(0);
tcPortraitUV=vec2(0);
#ifdef IS_GUI
ivec3 tcCode=ivec3(round(Color.rgb*255.));
bool tcCatalog=false;
if(textureSize(Sampler0,0).x>=2048) {
for(int padding=1;padding<=16;padding*=2) {
ivec2 origin=ivec2(padding);
if(all(equal(ivec3(round(texelFetch(Sampler0,origin,0).rgb*255.)),ivec3(84,67,69)))
&& int(round(texelFetch(Sampler0,origin+ivec2(1,0),0).b*255.))==4) {
tcCatalog=true;tcCatalogOrigin=origin;break;
}
}
}
if(tcCatalog) {
const vec2 corners[4]=vec2[](vec2(0,0),vec2(0,1),vec2(1,1),vec2(1,0));
for(int candidate=0;candidate<4;candidate++) {
vec2 corner=corners[candidate];
ivec2 origin=ivec2(round(UV0*vec2(textureSize(Sampler0,0))-corner*8.));
if(any(lessThan(origin,ivec2(0))) || any(greaterThanEqual(origin+ivec2(2,1),textureSize(Sampler0,0))))continue;
vec4 marker=texelFetch(Sampler0,origin,0);
if(marker.a<.99 || !all(equal(ivec3(round(marker.rgb*255.)),ivec3(84,67,80))))continue;
vec4 itemPixel=texelFetch(Sampler0,origin+ivec2(1,0),0);
vec4 flagsPixel=texelFetch(Sampler0,origin+ivec2(2,0),0);
if(itemPixel.a<.99 || flagsPixel.a<.99 || texelFetch(Sampler0,origin+ivec2(0,1),0).a>.01)continue;
ivec3 item=ivec3(round(itemPixel.rgb*255.));
ivec3 flags=ivec3(round(flagsPixel.rgb*255.));
int itemId=(item.r<<16)|(item.g<<8)|item.b;
int itemFlags=(flags.r<<16)|(flags.g<<8)|flags.b;
if(itemId<1 || itemId>16383 || itemFlags>257)continue;
int alpha=int(round(Color.a*255.));
tcGearData=ivec4(itemId,itemFlags,(tcCode.r<<16)|(tcCode.g<<8)|tcCode.b,alpha);
tcPortraitUV=corner;
pos.xy=Position.xy-corner*8.-(alpha<=192?vec2(1):vec2(0))+TC_PORTRAIT_OFFSET+corner*TC_PORTRAIT_SIZE;
break;
}
}
vec2 tcCorner=(UV0*64.-vec2(8.))/8.;
if (tcCode.r==15 && (tcCode.g>=160 && tcCode.g<=167) && tcCode.b<=240
&& all(equal(textureSize(Sampler0,0),ivec2(64)))
&& all(greaterThanEqual(tcCorner,vec2(-.001))) && all(lessThanEqual(tcCorner,vec2(1.001)))) {
tcPortraitCode=tcCode;
tcPortraitUV=tcCorner;
pos.xy=Position.xy-tcCorner*8.+vec2(0.,float(tcCode.b)+1.)+tcCorner*float(int[8](24,32,22,34,46,62,18,20)[tcCode.g-160]);
}
if ((tcCode.r==13 || tcCode.r==14) && (tcCode.g&224)==160
&& all(equal(textureSize(Sampler0,0),ivec2(64)))
&& all(greaterThanEqual(tcCorner,vec2(-.001))) && all(lessThanEqual(tcCorner,vec2(1.001)))) {
tcPortraitCode=tcCode;
tcPortraitUV=tcCorner;
pos.xy=Position.xy-tcCorner*8.+TC_PORTRAIT_OFFSET+tcCorner*TC_PORTRAIT_SIZE;
}
#endif
#endif
