// Water, still or wild. Ocarina notes ring on it, guitar notes throw jets of light. `storm` raises a real sea: every heavy hit
// goes off in it like a charge and rolls out as a wave, and the snare brings lightning.
float crest(vec2 u, float k){ return pow(1.-abs(2.*vn(u)-1.),k); }
float seaH(vec2 w){
  if(storm<.004) return 0.;
  float g=E(GROWL)*E(WOB), k=1.5+1.6*g, near=smoothstep(1.5,11.,w.y), h=0.;
  float s=.5+.5*sin(w.y*.42+T*1.5+3.*vn(w*.09+T*.07)); h+=1.0*s*s;
  h+=1.15*crest(rot(.5)*w*.17+vec2(T*.2,T*.42),k); h+=.5*crest(rot(-.7)*w*.41+vec2(-T*.35,T*.6),k); h+=.2*crest(rot(1.1)*w*1.02+vec2(T*.8,T*.5),k);
  h=(h-1.05)*1.9*(1.+.3*E(HEAVY)+.35*g);
  for(int i=hitRange.x;i<hitRange.y;i++){ float a=T-H[i].x; if(a<0.||a>1.6) continue; vec2 c=vec2((H[i].w-.5)*13.,12.+4.*fract(H[i].w*7.)); float d=length((w-c)*vec2(1.,.8)), r=a*11.;
    h+=H[i].y*(2.1*exp(-(d-r)*(d-r)*.35)*exp(-a*1.5)*smoothstep(0.,.1,a)+3.4*exp(-d*d*.8)*exp(-a*4.)); }
  return h*storm*near; }
vec2 sunDirY(){ return vec2(sunK.y/foc,1.); }
vec3 sky(vec3 d, bool refl){
  float h=max(d.y,0.); vec3 lo=mix(vec3(.16,.13,.24),vec3(.34,.035,.02),mood), hi=mix(vec3(.004,.01,.035),vec3(.012,.002,.006),mood);
  vec3 c=mix(lo,hi,1.-exp(-h*5.5)); c+=mix(vec3(.5,.24,.12),vec3(.75,.09,.02),mood)*exp(-h*17.)*(.35+.35*E(LOUD));
  if(dawn>0.){ float x=d.x/max(d.z,.2); vec3 day=mix(vec3(1.,.46,.17)*.85,vec3(.10,.13,.27),1.-exp(-h*3.4)); day+=vec3(1.,.36,.22)*.35*exp(-h*7.)*exp(-x*x*.9); c=mix(c,day,dawn); }   // the sunrise
  c*=1.-.72*storm*(1.-.55*exp(-h*9.));
  vec2 q=d.xz/(d.y+.12); if(storm>.01){ vec2 e=vec2(d.x,d.y-sunDirY().x); float r=length(e); q=mix(q,rot(1.6*exp(-r*2.2)+T*.05)*e*(3.+2./(r+.25)),storm*.85); }   // the clouds wind up round the sun
  float cl=fbm(q*.55+vec2(T*.013,T*.006)); c*=.55+.9*cl;
  c+=mix(vec3(.1,.16,.3),vec3(.5,.05,.02),mood)*pow(cl,3.)*exp(-h*3.)*(.35+E(VOICE)+E(OOH)+storm);
  if(storm>.3&&d.y>.004) for(int i=hitRange.x;i<hitRange.y;i++){ float a=T-H[i].x; if(H[i].z!=1.||a<0.||a>.7) continue; float x0=(H[i].w<.5?-1.:1.)*(.32+.5*fract(H[i].w*9.)); // lightning
    float e=exp(-a*6.)*storm, y=d.y, z=d.x/max(d.z,.2)-x0; float j=(fbm(vec2(y*7.+H[i].w*50.,H[i].w*9.))-.5)*.42+(vn(vec2(y*46.,H[i].w*30.))-.5)*.035; float b=abs(z-j);
    c+=vec3(.8,.72,1.)*(exp(-b*b*70000.)*5.+.010/(b+.02))*e; c+=vec3(.35,.2,.45)*cl*cl*exp(-z*z*7.)*e*.8; }
  if(!refl){ vec2 g=vec2(atan(d.x,d.z),d.y)*95.; vec2 id=floor(g); float s=h2(id); vec2 o=fract(g)-.5-(vec2(h1(s*91.),h1(s*57.))-.5)*.6;
    float tw=.5+.5*sin(T*(1.+3.*h1(s*13.))+s*90.); c+=vec3(.75,.85,1.)*step(.955,s)*exp(-dot(o,o)*130.)*(.25+.5*tw+.9*E(HAT)*step(.985,s))*sat(h*5.)*(1.-.8*mood)*(1.-storm)*sat(1.-dawn*1.6); }
  return c; }
vec3 rimC(){ return mix(vec3(1.,.62,.36),BLOOD,mood); }
// the sun uncovered, and the moon that slides over it: `moon` is how far it still has to go, in sun radii
vec3 eclipse(vec2 s, vec3 c, bool refl){
  float R=sunK.z, d=length(s), f=1.-sat(moon/2.06), open=1.-f; vec2 u=normalize(vec2(.82,.57)); float md=length(s-u*moon*R);
  float disc=smoothstep(R+.004,R-.004,d), cover=smoothstep(R*1.015+.004,R*1.015-.004,md), low=sat((sunK.y+.25)/.5);
  vec3 bg=c, ring=blackSun(s,R,bg,rimC(),.7+E(LOUD)), total=bg+ring; float corona=smoothstep(.80,1.,f); c*=1.-.97*disc*cover*smoothstep(0.,.35,f);
  c=mix(c,total,corona*(1.-disc)+disc*cover*corona);
  vec3 hot=mix(vec3(1.,.27,.055),vec3(1.,.52,.17),low); float o=max(d-R,0.);
  c+=hot*disc*(1.-cover)*(1.5+.75*low)*sqrt(1.-.72*sat(d*d/(R*R)));
  c+=hot*(exp(-o/(R*.45))*.55+exp(-o/(R*2.2))*.24)*pow(open,.8)*(1.-disc*cover);
  vec2 q=s+u*R; float dq=length(q), bead=smoothstep(.30,.07,moon)*smoothstep(0.,.03,moon); c+=vec3(1.,.86,.66)*bead*(.0035/(dq*dq+.0012)*(1.-.8*disc*cover)+.05/(dq+.05)*(1.-.93*disc*cover));      // the last bead of light
  return c; }
vec3 skySun(vec3 d, bool refl){ vec3 c=sky(d,refl); vec2 s=vec2(d.x,d.y)/max(d.z,.05)*foc-vec2(0,sunK.y); if(moon>0.) return eclipse(s,c,refl)*(refl?.8:1.); return c+blackSun(s,sunK.z,c,rimC(),.7+E(LOUD))*(refl?.7:1.); }
vec2 jetAt(int i){ return vec2(mix(-4.6,4.6,G[i].z)*(G[i].w<.5?1.:-1.),8.+3.*h1(float(i)*1.7)); }
// draws with the camera already set; depth comes back in `hitT`
vec3 waterWorld(vec2 p, out float hitT){
  vec3 rd=ray(p), c; hitT=1e5; float top=storm*(6.+4.*E(BOOM))+.02, t=-1.;
  if(storm<.004){ if(rd.y<0.) t=-ro.y/min(rd.y,-1e-4); }
  else { t=ro.y>top?(rd.y<0.?(top-ro.y)/rd.y:-1.):.2;
    if(t>=0.){ float pt=t; bool ok=false; for(int i=0;i<120;i++){ vec3 q=ro+rd*t; float d=q.y-seaH(q.xz); if(d<.002*t){ ok=true; break; } if(t>130.||(rd.y>0.&&q.y>top)) break; pt=t; t+=max(d*.45,.010*t); }
      if(ok){ float a=pt,b=t; for(int i=0;i<5;i++){ float m=(a+b)*.5; vec3 q=ro+rd*m; if(q.y<seaH(q.xz)) b=m; else a=m; } t=b; } else t=rd.y<-.002?-ro.y/rd.y:-1.; } }
  if(t<0.) c=skySun(rd,false);
  else {
    hitT=t; vec2 w=ro.xz+rd.xz*t; vec2 g=vec2(0); vec3 add=vec3(0); float far=exp(-t*.02), ht=seaH(w);
    vec2 q=w*vec2(.7,1.1); float e=.05, amp=mix(.018,.12,mood)*(1.+E(BASS)*mood)*(1.-.35*storm);
    #define W(u) (vn(u*1.3+vec2(T*.25,T*.4))+.5*vn(u*3.1-vec2(T*.5,T*.2))+.25*vn(u*7.+T*.6))
    float a0=W(q); g+=vec2(W(q+vec2(e,0))-a0,W(q+vec2(0,e))-a0)/e*amp;
    if(storm>.004){ float s=.02+.004*t; g+=vec2(seaH(w+vec2(s,0))-ht,seaH(w+vec2(0,s))-ht)/s; }
    float calm=1.-sat(storm*1.5);
    for(int i=noteRange.x;i<noteRange.y;i++){ vec4 n=N[i]; float age=T-n.x; if(age<0.||age>9.) continue;
      vec2 o=vec2((n.z-16.)*.17+(h1(float(i))-.5)*1.2,5.+4.5*h1(float(i)*3.7)); vec2 dv=w-o; float d=length(dv)+1e-3, r=age*1.35;
      float env=exp(-pow((d-r)/(.28+.1*age),2.))*exp(-age*.42)*n.w*calm; float ph=(d-r)*11.;
      g+=dv/d*cos(ph)*env*.22;
      add+=mix(vec3(.45,.75,1.),WARM,.5+.5*sin(n.z))*(env*(.5+.5*sin(ph))*.32 + exp(-d*d*9.)*exp(-age*2.2)*1.6*calm)*n.w; }
    for(int i=leadRange.x;i<leadRange.y;i++){ float age=T-G[i].x; if(age<0.||age>1.5) continue; vec2 dv=w-jetAt(i); float d=length(dv)+1e-3, r=age*2.6;       // where each guitar note struck
      float v=exp(-pow((d-r)/.16,2.))*exp(-age*3.); g+=dv/d*v*.3; add+=hue(G[i].z,G[i].w)*(v*.5+exp(-d*d*7.)*exp(-age*7.)*1.4)*(G[i].w<.5?1.:.45); }
    for(int k=0;k<3;k++){ float back=float(k)*.45; float v=at(KICK,T-back); vec2 dv=w-vec2(0,14.); float d=length(dv)+1e-3; g+=dv/d*v*.02*exp(-pow(d-back*9.-1.,2.)*.4); }
    vec3 n=normalize(vec3(-g.x,1.,-g.y)); n=normalize(mix(vec3(0,1,0),n,.35+.65*max(far,storm)));
    vec3 r=reflect(rd,n); r.y=abs(r.y); float fr=.06+.94*pow(1.-max(dot(-rd,n),0.),4.);
    c=skySun(r,true)*fr*(1.-.35*storm);
    if(storm>.004){ float up=sat(ht/(3.6*storm+.01)); vec3 l=normalize(vec3(0,sunDirY().x,1.)); float back=pow(max(dot(rd,l),0.),6.);      // light through the crests, and foam on them
      c+=mix(BLOOD*.7,vec3(1.,.17,.04),up)*pow(up,2.2)*(.03+.42*back)*storm*(.4+.6*E(LOUD))*(.35+1.1*fbm(w*vec2(3.,1.4)+vec2(0,ht*1.5)));
      float lace=crest(w*vec2(2.6,1.7)+vec2(ht*.9,T*.5),5.)+.6*crest(w*vec2(6.1,4.3)-vec2(T*.6,ht*2.),6.); float foam=sat(lace)*smoothstep(.30,.95,up+.25*vn(w*1.3))+.45*smoothstep(.86,1.05,up+.12*vn(w*5.)); c+=mix(vec3(.9,.42,.3),vec3(.75,.7,1.),E(SNARE)*.6)*foam*storm*.34*far*(.6+.6*E(HEAVY)); }
    c+=add*far; vec3 fogc=sky(normalize(vec3(rd.x,.002,rd.z)),true)*(1.-.45*storm); c=mix(fogc,c,sat(exp(-t*(.012+.006*storm))+.05*(1.-storm))); }
  // the jets, drawn over it: each a droplet on a ballistic path with its streak, and its reflection
  for(int i=leadRange.x;i<leadRange.y;i++){ float a=T-G[i].x; if(a<0.||a>.95) continue; vec2 b=jetAt(i); float v=3.2+3.6*G[i].z, base=storm>.004?seaH(b):0.; float who=G[i].w;
    vec3 col0=hue(G[i].z,who)*exp(-a*2.6)*(who<.5?1.:.4);
    for(int k=0;k<3;k++){ float f=float(k), vk=v*(1.-.24*f), sx=(h1(float(i)+f*9.)-.5)*1.1*f; float y1=vk*a-5.5*a*a, a2=max(a-.10,0.), y0=vk*a2-5.5*a2*a2; if(y1<0.) continue;
      vec3 s1=proj(vec3(b.x+sx*a,base+y1,b.y)), s0=proj(vec3(b.x+sx*a2,base+max(y0,0.),b.y)); if(s1.z>hitT+3.) continue; float d=seg(p,s0.xy,s1.xy), wd=mix(.046,.034,sat(storm*3.))/s1.z; c+=col0*(exp(-d*d/(wd*wd))*(1.5-.4*f)+.16*wd/(d+wd));
      if(storm<.2){ s1=proj(vec3(b.x+sx*a,-y1,b.y)); s0=proj(vec3(b.x+sx*a2,-max(y0,0.),b.y)); d=seg(p,s0.xy,s1.xy); wd*=2.2; c+=col0*exp(-d*d/(wd*wd))*.22; } } }
  if(storm>.02){ for(int l=0;l<3;l++){ float f=float(l); vec2 g=rot(.18)*p*vec2(26.+14.*f,2.2+f)+vec2(0,T*(9.+3.*f)); vec2 id=floor(g); float h=h2(id+f*31.); vec2 o=fract(g)-.5; c+=mix(vec3(.6,.25,.2),vec3(.7,.75,1.),.3+.5*E(SNARE))*step(.8,h)*exp(-o.x*o.x*60.)*smoothstep(.5,.0,abs(o.y))*.05*storm; } }
  return c; }
