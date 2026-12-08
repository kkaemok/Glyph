#ifdef VULKAN
#ifdef IS_GUI
if(tcGearData.x!=0) {
vec4 equipment=teEquipment(tcPortraitUV,tcGearData);
equipment.a*=ColorModulator.a;
#ifdef OIT_ALPHA_ONLY
executeAlphaOnlyPhase(gl_FragCoord.z,equipment.a);
#else
fragColor=equipment;
#endif
return;
}
if (tcPortraitCode.r!=0) {
if(tcPortraitCode.r==15) {
ivec2 facePixel=clamp(ivec2(tcPortraitUV*8.),ivec2(0),ivec2(7));
vec4 base=texelFetch(Sampler0,ivec2(8,8)+facePixel,0);
vec4 hat=texelFetch(Sampler0,ivec2(40,8)+facePixel,0);
vec4 face=vec4(mix(base.rgb,hat.rgb,hat.a),base.a+hat.a*(1.-base.a));
face.a*=vertexColor.a*ColorModulator.a;
if(face.a<.1)discard;
#ifdef OIT_ALPHA_ONLY
executeAlphaOnlyPhase(gl_FragCoord.z,face.a);
#else
fragColor=face;
#endif
return;
}
vec4 portrait=tcPlayer(tcPortraitUV,tcPortraitCode,GameTime);
portrait.a*=vertexColor.a*ColorModulator.a;
if (portrait.a<.1) discard;
#ifdef OIT_ALPHA_ONLY
executeAlphaOnlyPhase(gl_FragCoord.z,portrait.a);
#else
fragColor=portrait;
#endif
return;
}
#endif
#endif
