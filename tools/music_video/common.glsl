#version 430
// Shared by every world: the music as functions of time, the camera, and the black sun.
layout(std430, binding=0) readonly buffer B0 { float F[]; };      // [channel][frame]
layout(std430, binding=1) readonly buffer B1 { float S[]; };      // [band][frame]
layout(std430, binding=2) readonly buffer B2 { float Y[]; };      // [nylon string][frame]
layout(std430, binding=3) readonly buffer B3 { vec4 N[]; };       // ocarina notes: start, length, pitch, weight
layout(std430, binding=4) readonly buffer B4 { vec4 G[]; };       // guitar notes: start, length, place 0..1, 0 lead / 1 second
layout(std430, binding=5) readonly buffer B5 { vec4 H[]; };       // heavy hits: start, strength, kind, seed
layout(std430, binding=6) readonly buffer B6 { float R[]; };      // the ridges' own spectrum, quick to rise: [channel*64+band][frame]
uniform ivec2 leadRange, hitRange; uniform vec3 sunK; uniform float storm, rise, turn, dive, dawn, moon, gap, space;   // sunK: horizon, sun above it, its radius
uniform vec2 res; uniform float T; uniform int frames; uniform vec2 jit; uniform ivec2 noteRange; uniform float local; // local: seconds into this scene
uniform float mood, weight;                                                // per scene: 0 calm .. 1 storm
in vec2 frag; out vec4 col;
#define PI 3.14159265
#define sat(x) clamp(x,0.,1.)
float at(int c, float t){ float f=clamp(t*60.,0.,float(frames-2)); int i=int(f); return mix(F[c*frames+i],F[c*frames+i+1],fract(f)); }
float specAt(float b, float t){ b=clamp(b,0.,62.99); int i=int(clamp(t*60.,0.,float(frames-1))); int k=int(b);
  return t<0.?0.:mix(S[k*frames+i],S[(k+1)*frames+i],fract(b)); }
float ridgeBand(int k, float t){ float f=clamp(t*60.,0.,float(frames-2)); int i=int(f); return mix(R[k*frames+i],R[k*frames+i+1],fract(f)); }
float ridgeAt(int ch, float b, float t){ b=clamp(b,1.,61.); int k=int(b); float f=b-float(k), g=1.-f; k+=ch*64;      // cubic, so the line is a curve and not a chain
  return (g*g*g*ridgeBand(k-1,t)+(3.*f*f*f-6.*f*f+4.)*ridgeBand(k,t)+(3.*g*g*g-6.*g*g+4.)*ridgeBand(k+1,t)+f*f*f*ridgeBand(k+2,t))/6.; }
float nyl(int s, float t){ return t<0.?0.:Y[s*frames+int(clamp(t*60.,0.,float(frames-1)))]; }
const int KICK=0,SNARE=1,HAT=2,CRASH=3,TOM=4,BASS=5,EMBER=7,LEAD=8,HEAVY=9,GROWL=11,WOB=12,VOICE=13,OOH=14,SCREAM=15,RISER=16,BOOM=17,LOUD=18,TWIN=19,TRAVEL=20,NYL=21,FALL=22,TWINON=23,MEL=24,MELA=25,MEL2=26,MELA2=27;
#define E(c) at(c,T)
float h1(float n){ return fract(sin(n*127.1)*43758.5453); }
float h2(vec2 p){ p=fract(p*vec2(123.34,456.21)); p+=dot(p,p+45.32); return fract(p.x*p.y); }
float vn(vec2 p){ vec2 i=floor(p),f=fract(p); f=f*f*(3.-2.*f);
  return mix(mix(h2(i),h2(i+vec2(1,0)),f.x),mix(h2(i+vec2(0,1)),h2(i+vec2(1,1)),f.x),f.y); }
float fbm(vec2 p){ float a=.5,s=0.; for(int i=0;i<5;i++){ s+=a*vn(p); p=mat2(1.6,1.2,-1.2,1.6)*p; a*=.5; } return s; }
mat2 rot(float a){ float c=cos(a),s=sin(a); return mat2(c,-s,s,c); }
float seg(vec2 p, vec2 a, vec2 b){ vec2 d=b-a; return length(p-a-d*sat(dot(p-a,d)/max(dot(d,d),1e-6))); }

vec3 ro, cf, cr, cu; float foc;
void camera(vec3 o, vec3 target, float roll, float f){ ro=o; cf=normalize(target-o); cr=normalize(cross(vec3(0,1,0),cf)); cu=cross(cf,cr);
  vec3 r=cr*cos(roll)+cu*sin(roll); cu=cu*cos(roll)-cr*sin(roll); cr=r; foc=f; }
vec3 ray(vec2 p){ return normalize(cf*foc+cr*p.x+cu*p.y); }
vec3 proj(vec3 w){ vec3 d=w-ro; float z=dot(d,cf); return vec3(vec2(dot(d,cr),dot(d,cu))*foc/max(z,.05),z); }

float sway(){ return .035*sin(T*.19); }                             // one roll for every scene with a horizon
// a camera whose horizon stands at sunK.x, so the sun stays put from scene to scene
void horizonCam(vec3 o, float f){ camera(o,o+vec3(0,-sunK.x/f,1.),sway(),f); }
vec3 hue(float x, float who){ return who<.5?mix(mix(vec3(1.,.32,.10),vec3(1.,.72,.22),sat(x*2.)),vec3(1.,.93,.75),sat(x*2.-1.)):mix(mix(vec3(.45,.2,1.),vec3(.15,.55,1.),sat(x*2.)),vec3(.6,1.,.95),sat(x*2.-1.)); }
const vec3 WARM=vec3(1.,.55,.18), COLD=vec3(.22,.5,1.), BLOOD=vec3(1.,.09,.03);
// a point of light with a soft halo; z sets its size
vec3 glow(float d, float z, float size, vec3 c){ float r=size/max(z,.3); return c*(r*r/(d*d+r*r*.12)*.055 + exp(-d*d/(r*r*.6))*1.6); }
// the black sun: a hole with a thin burning rim
vec3 blackSun(vec2 p, float r, inout vec3 bg, vec3 c, float power){
  float d=length(p), a=atan(p.x,p.y); float b=abs(a)/PI*46.+4.;
  float cor=specAt(b,T-max(d-r,0.)*.35);
  bg*=smoothstep(r-.004,r+.006,d);
  float o=max(d-r,0.);
  vec3 g=c*(exp(-o*o/(r*r*.0009))*1.5 + exp(-o/(r*.16))*.35*power*(.3+cor*1.4) + exp(-o/(r*.9))*.07*power);
  return g*smoothstep(r-.012,r+.002,d); }
