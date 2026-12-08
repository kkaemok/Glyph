#ifdef VULKAN
layout(location = 10) in vec2 tcPortraitUV;
layout(location = 11) flat in ivec3 tcPortraitCode;
layout(location = 12) flat in ivec4 tcGearData;
layout(location = 13) flat in ivec2 tcCatalogOrigin;
#ifdef IS_GUI
#ifndef MINECRAFT_GLOBALS_GLSL
#define MINECRAFT_GLOBALS_GLSL
layout(std140) uniform Globals {
ivec3 CameraBlockPos;
float GlintAlpha;
vec3 CameraOffset;
float GameTime;
vec2 ScreenSize;
int MenuBlurRadius;
int UseRgss;
};
#endif
const vec2 TC_PORTRAIT_OFFSET=vec2(34.,48.);
const vec2 TC_PORTRAIT_SIZE=vec2(176.,171.);
#ifndef TUNACAN_PORTRAIT_GLSL
#define TUNACAN_PORTRAIT_GLSL
const float TC_TAU = 6.28318530718;
mat3 tcRX(float a) { float c=cos(a),s=sin(a); return mat3(1,0,0, 0,c,s, 0,-s,c); }
mat3 tcRY(float a) { float c=cos(a),s=sin(a); return mat3(c,0,-s, 0,1,0, s,0,c); }
mat3 tcRZ(float a) { float c=cos(a),s=sin(a); return mat3(c,s,0, -s,c,0, 0,0,1); }
vec2 tcSkinUV(vec3 p, vec3 n, vec3 size, vec2 origin) {
vec2 uv;
float w=size.x,h=size.y,d=size.z;
if      (n.x < -.5) uv=vec2(p.z, d+h-p.y);
else if (n.x >  .5) uv=vec2(d+w+d-p.z, d+h-p.y);
else if (n.y >  .5) uv=vec2(d+p.x, p.z);
else if (n.y < -.5) uv=vec2(d+w+p.x, d-p.z);
else if (n.z >  .5) uv=vec2(d+p.x, d+h-p.y);
else               uv=vec2(2.*d+2.*w-p.x, d+h-p.y);
return floor(origin+uv);
}
void tcBox(vec3 ro, vec3 rd, vec3 pivot, vec3 center, vec3 size,
mat3 pose, vec2 skinOrigin, float inflate,
inout float nearest, inout vec4 result) {
mat3 inversePose=transpose(pose);
vec3 o=inversePose*(ro-pivot)-center, d=inversePose*rd;
vec3 safeD=mix(vec3(.000001),d,greaterThan(abs(d),vec3(.000001)));
vec3 halfSize=size*.5+inflate;
vec3 a=(-halfSize-o)/safeD, b=(halfSize-o)/safeD;
vec3 lo=min(a,b), hi=max(a,b);
float enter=max(max(lo.x,lo.y),lo.z), leave=min(min(hi.x,hi.y),hi.z);
if (enter>leave || leave<0. || enter>nearest) return;
for (int face=0;face<2;face++) {
float t=face==0 ? enter : leave;
if (t<0. || t>=nearest) continue;
vec3 hit=o+d*t;
vec3 q=hit/halfSize;
vec3 normal=vec3(0);
if (abs(q.x)>abs(q.y) && abs(q.x)>abs(q.z)) normal.x=sign(q.x);
else if (abs(q.y)>abs(q.z)) normal.y=sign(q.y);
else normal.z=sign(q.z);
vec3 pixel=clamp((q*.5+.5)*size,vec3(.0001),size-.0001);
vec2 uv=tcSkinUV(pixel,normal,size,skinOrigin);
vec4 albedo=texelFetch(Sampler0,ivec2(uv),0);
if (albedo.a<.1) continue;
vec3 worldNormal=pose*normal;
float light=.64+.36*max(dot(worldNormal,normalize(vec3(-.4,.8,1))),0.);
result=vec4(albedo.rgb*light,albedo.a);
nearest=t;
break;
}
}
vec4 tcPlayer(vec2 uv, ivec3 code, float gameTime) {
float seconds=gameTime*1200.;
int mode=code.b&3;
float yaw=float((code.b>>2)&31)*TC_TAU/32.;
if ((code.b&128)!=0) {
const float speeds[4]=float[](.025,.05,.1,.2);
yaw+=seconds*TC_TAU*speeds[code.g&3];
}
float zoom=.75+float((code.g>>2)&7)*.125;
bool slim=code.r==14;
float walk=mode==1 ? .65*sin(seconds*TC_TAU*1.25) : .035*sin(seconds*TC_TAU*.25);
float breath=.10*sin(seconds*TC_TAU*.25);
mat3 headPose=tcRY(.08*sin(seconds*TC_TAU*.125))*tcRX(.025*cos(seconds*TC_TAU*.25));
mat3 rightArm=tcRX(walk)*tcRZ(-.025);
mat3 leftArm=tcRX(-walk)*tcRZ(.025);
if (mode==2) rightArm=tcRZ(-2.5+.18*sin(seconds*TC_TAU))*tcRX(.12*sin(seconds*TC_TAU*.5));
vec3 target=vec3(0,16,0), camera=target+vec3(0,4,64)/zoom;
vec3 forward=normalize(target-camera), side=normalize(cross(forward,vec3(0,1,0)));
vec3 up=cross(side,forward);
vec2 screen=(uv-.5)*vec2(TC_PORTRAIT_SIZE.x/TC_PORTRAIT_SIZE.y,1.);
vec3 rd=normalize(forward+.61*(side*screen.x-up*screen.y));
mat3 orbit=tcRY(-yaw);
vec3 ro=orbit*camera;
rd=orbit*rd;
float nearest=1000.;
vec4 result=vec4(0);
vec4 baseColor=vec4(0);
float armWidth=slim ? 3. : 4.;
float armCenter=slim ? .5 : 1.;
vec3 bob=vec3(0,breath,0);
for (int layer=0;layer<2;layer++) {
float inflate=layer==0 ? 0. : .25;
vec2 add=vec2(0,layer*16);
tcBox(ro,rd,vec3(0,24,0)+bob,vec3(0,4,0),vec3(8),headPose,
vec2(layer*32,0),layer==0 ? 0. : .5,nearest,result);
tcBox(ro,rd,vec3(0,24,0)+bob,vec3(0,-6,0),vec3(8,12,4),mat3(1),
vec2(16,16)+add,inflate,nearest,result);
tcBox(ro,rd,vec3(-5,22,0)+bob,vec3(-armCenter,-4,0),vec3(armWidth,12,4),rightArm,
vec2(40,16)+add,inflate,nearest,result);
tcBox(ro,rd,vec3(5,22,0)+bob,vec3(armCenter,-4,0),vec3(armWidth,12,4),leftArm,
vec2(32+layer*16,48),inflate,nearest,result);
tcBox(ro,rd,vec3(-1.9,12,0)+bob,vec3(0,-6,0),vec3(4,12,4),tcRX(-walk),
vec2(0,16)+add,inflate,nearest,result);
tcBox(ro,rd,vec3(1.9,12,0)+bob,vec3(0,-6,0),vec3(4,12,4),tcRX(walk),
vec2(layer==0 ? 16 : 0,48),inflate,nearest,result);
if (layer==0) baseColor=result;
}
if (result.a<1. && baseColor.a>.99)
result=vec4(mix(baseColor.rgb,result.rgb,result.a),1.);
return result;
}
#endif
#ifndef TUNACAN_EQUIPMENT_GLSL
#define TUNACAN_EQUIPMENT_GLSL
int teRead(int n) { ivec3 b=ivec3(round(texelFetch(Sampler0,tcCatalogOrigin+ivec2(n%2048,n/2048),0).rgb*255.));return (b.r<<16)|(b.g<<8)|b.b; }
float teF(int n) {return float(teRead(n)-8388608)/4096.;}
vec3 teVec(int n) {return vec3(teF(n),teF(n+1),teF(n+2));}
bool teBounds(vec3 ro,vec3 rd,vec3 lo,vec3 hi,float maximum) {
vec3 d=mix(vec3(.000001),rd,greaterThan(abs(rd),vec3(.000001)));
vec3 a=(lo-ro)/d,b=(hi-ro)/d;vec3 near=min(a,b),far=max(a,b);
return max(max(near.x,near.y),near.z)<=min(min(far.x,far.y),far.z) && min(min(far.x,far.y),far.z)>=0. && max(max(near.x,near.y),near.z)<maximum;
}
float teBox(vec3 ro,vec3 rd,vec3 center,vec3 size) {
vec3 d=mix(vec3(.000001),rd,greaterThan(abs(rd),vec3(.000001)));
vec3 a=(center-size*.5-ro)/d,b=(center+size*.5-ro)/d;
vec3 near=min(a,b),far=max(a,b);float t=max(max(near.x,near.y),near.z);
return t<=min(min(far.x,far.y),far.z)&&t>0.?t:1000.;
}
void teRig(vec2 uv,ivec3 code,out vec3 ro,out vec3 rd,out mat3 poses[6],out vec3 pivots[6]) {
float seconds=GameTime*1200.,yaw=float((code.b>>2)&31)*TC_TAU/32.;
const float speeds[4]=float[](.025,.05,.1,.2);
if((code.b&128)!=0)yaw+=seconds*TC_TAU*speeds[code.g&3];
float zoom=.75+float((code.g>>2)&7)*.125;
vec3 target=vec3(0,16,0),camera=target+vec3(0,4,64)/zoom,forward=normalize(target-camera);
vec3 side=normalize(cross(forward,vec3(0,1,0))),up=cross(side,forward);
vec2 screen=(uv-.5)*vec2(TC_PORTRAIT_SIZE.x/TC_PORTRAIT_SIZE.y,1.);
ro=tcRY(-yaw)*camera;rd=tcRY(-yaw)*normalize(forward+.61*(side*screen.x-up*screen.y));
float walk=(code.b&3)==1?.65*sin(seconds*TC_TAU*1.25):.035*sin(seconds*TC_TAU*.25);
vec3 bob=vec3(0,.1*sin(seconds*TC_TAU*.25),0);
poses[0]=tcRY(.08*sin(seconds*TC_TAU*.125))*tcRX(.025*cos(seconds*TC_TAU*.25));poses[1]=mat3(1);
poses[2]=tcRX(walk)*tcRZ(-.025);poses[3]=tcRX(-walk)*tcRZ(.025);
if((code.b&3)==2)poses[2]=tcRZ(-2.5+.18*sin(seconds*TC_TAU))*tcRX(.12*sin(seconds*TC_TAU*.5));
poses[4]=tcRX(-walk);poses[5]=tcRX(walk);
pivots[0]=vec3(0,24,0)+bob;pivots[1]=vec3(0,24,0)+bob;pivots[2]=vec3(-5,22,0)+bob;pivots[3]=vec3(5,22,0)+bob;pivots[4]=vec3(-1.9,12,0)+bob;pivots[5]=vec3(1.9,12,0)+bob;
}
void teMesh(int id,vec3 ro,vec3 rd,mat3 poses[6],vec3 pivots[6],bool slim,vec3 dye,bool textured,inout float nearest,inout vec4 result) {
for(int bone=0;bone<6;bone++) {
int root=teRead(64+id*10+bone);if(root==0)continue;
vec3 pivot=pivots[bone];
if(slim && teRead(64+id*10+7)==1 && (bone==2 || bone==3))pivot.x+=bone==2?.5:-.5;
vec3 o=transpose(poses[bone])*(ro-pivot),d=transpose(poses[bone])*rd;
int stack[32];int top=1;stack[0]=root;
for(int step=0;step<2048 && top>0;step++) {
int n=stack[--top];if(!teBounds(o,d,teVec(n),teVec(n+3),nearest))continue;
int count=teRead(n+9);
if(count==0){if(top<30){stack[top++]=teRead(n+6);stack[top++]=teRead(n+7);}continue;}
int base=teRead(n+8);
for(int i=0;i<8;i++) {
if(i>=count)break;int t=base+i*22;
vec3 a=teVec(t),b=teVec(t+3),c=teVec(t+6),e1=b-a,e2=c-a,p=cross(d,e2);
float det=dot(e1,p);if(abs(det)<.0000001)continue;
vec3 s=o-a;float u=dot(s,p)/det;if(u<0.||u>1.)continue;
vec3 q=cross(s,e1);float v=dot(d,q)/det;if(v<0.||u+v>1.)continue;
float distance=dot(e2,q)/det;if(distance<=0.||distance>=nearest)continue;
if(!textured){nearest=distance;result=vec4(1);continue;}
vec2 uv=(vec2(teRead(t+9),teRead(t+10))*(1.-u-v)+vec2(teRead(t+11),teRead(t+12))*u+vec2(teRead(t+13),teRead(t+14))*v)/256.;
uv+=vec2(teRead(64+id*10+8)-8388608,teRead(64+id*10+9)-8388608);
int frame=teRead(t+16),frames=teRead(t+17),time=max(teRead(t+18),1);
uv.y+=float(teRead(3)+(int(GameTime*24000./float(time))%max(frames,1))*frame);
vec4 texel=texelFetch(Sampler0,tcCatalogOrigin+ivec2(floor(uv)),0);
if(teRead(t+19)!=0 && frames>1) {
float elapsed=GameTime*24000./float(time);int current=int(elapsed)%frames;
ivec2 next=tcCatalogOrigin+ivec2(floor(uv))+ivec2(0,(((current+1)%frames)-current)*frame);
texel=mix(texel,texelFetch(Sampler0,next,0),fract(elapsed));
}
if(texel.a<.1)continue;
vec3 normal=poses[bone]*normalize(cross(e1,e2));
float light=(teRead(t+15)&2)!=0?1.:.68+.32*abs(dot(normal,normalize(vec3(-.4,.8,.5))));
int packedTint=teRead(t+20);vec3 constantTint=vec3((packedTint>>16)&255,(packedTint>>8)&255,packedTint&255)/255.;
result=vec4(texel.rgb*light*constantTint*((teRead(t+15)&1)!=0?dye:vec3(1)),texel.a);nearest=distance;
}
}
}
}
vec4 teEquipment(vec2 uv,ivec4 data) {
if(data.w<1||data.w>192)discard;
int flags=data.y,low=(flags&2)!=0?flags>>2:data.z&1023;
int pose=data.w-1;bool rotating=pose>=96;if(rotating)pose-=96;
ivec3 code=ivec3((low&32)!=0?14:13,160|((low&7)<<2)|((low>>3)&3),(pose>>5)|((pose&31)<<2)|(rotating?128:0));
int mask=(low>>6)&15;
vec3 ro,rd;mat3 poses[6];vec3 pivots[6];teRig(uv,code,ro,rd,poses,pivots);
float body=1000.;
for(int bone=0;bone<6;bone++) {
vec3 o=transpose(poses[bone])*(ro-pivots[bone]),d=transpose(poses[bone])*rd;
vec3 center=bone==0?vec3(0,4,0):bone==1?vec3(0,-6,0):bone==2?vec3(code.r==14?-.5:-1.,-4,0):bone==3?vec3(code.r==14?.5:1.,-4,0):vec3(0,-6,0);
vec3 size=bone==0?vec3(8):bone==1?vec3(8,12,4):bone<4?vec3(code.r==14?3.:4.,12,4):vec3(4,12,4);
body=min(body,teBox(o,d,center,size));
}
float nearest=body+.001;vec4 color=vec4(0);
vec3 tint=(flags&2)!=0?vec3((data.z>>16)&255,(data.z>>8)&255,data.z&255)/255.:vec3(1);
teMesh(data.x,ro,rd,poses,pivots,code.r==14,tint,true,nearest,color);
if(color.a<.1)discard;
int other=(flags&2)!=0?0:(data.z>>10)&16383;
if(other!=0) {float otherDistance=nearest;vec4 unused=vec4(0);teMesh(other,ro,rd,poses,pivots,code.r==14,vec3(1),true,otherDistance,unused);if(otherDistance<nearest-.001)discard;}
if(teRead(64+data.x*10+7)==1) {
float armorDistance=1000.;vec4 unused=vec4(0);
for(int slot=0;slot<4;slot++) {
if((mask&(1<<slot))==0)continue;
int shell=teRead(8+slot);
if(shell!=0)teMesh(shell,ro,rd,poses,pivots,code.r==14,vec3(1),false,armorDistance,unused);
}
bool behind=armorDistance<nearest-.001;
bool front=(flags&256)!=0;
if(front==behind)discard;
}
if((flags&1)!=0) {float shine=pow(max(0.,sin((uv.x+uv.y*.6+GameTime*42.)*45.)),14.);color.rgb+=vec3(.25,.08,.45)*shine;}
return color;
}
#endif
#endif
#endif
