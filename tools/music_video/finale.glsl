// Everything at once: twin lights climbing against the black sun, over a storm, with the machine broken into a ring of debris.
vec3 sunC;
float sunR(){ return sunK.z+(.03*E(BASS)+.035*E(KICK)+.08*E(BOOM))*sat(sunK.z*2.); }
vec3 dusk(float up){ up*=1.; return mix(vec3(.13,.017,.009),vec3(.004,.002,.010),1.-exp(-max(up,0.)*1.9)); }
const float END=400.;                                             // the last hit
float fallIn(){ return smoothstep(END,END+1.45,T); }
vec3 heaven(vec2 p, float hz, float sp){
  float up=p.y-hz; vec3 c=dusk(up); if(sp>0.) c=mix(c,stars(spaceDir(p-sunC.xy)),sp);
  vec2 q=p-sunC.xy; float a=atan(q.x,q.y), d=length(q); float rays=fbm(vec2(a*3.5+T*.05,d*.7-at(TRAVEL,T)*.35)); 
  c+=mix(BLOOD,WARM,.28)*pow(rays,3.6)*exp(-d*.95)*(.6+1.7*E(LOUD)+1.4*E(CRASH))*(1.-.65*sp)*(1.-fallIn());
  float r=sunR(); c+=blackSun(q,r,c,mix(vec3(1.,.42,.14),vec3(1.,.8,.55),.25*E(LOUD)),1.5+1.3*E(CRASH)+E(BOOM));
  return c; }
// the twin guitars play the sun: the lead bursts from its right rim, the harmony from its left, low notes at the foot, high at the crown
vec3 flares(vec2 p){ vec3 c=vec3(0); vec2 q=p-sunC.xy; float d=length(q), r=sunR();
  for(int i=leadRange.x;i<leadRange.y;i++){ float a=T-G[i].x; if(a<0.||a>.9) continue; float who=G[i].w, an=mix(1.65,.10,G[i].z*G[i].z)*(who<.5?1.:-1.);
    vec2 u=vec2(sin(an),cos(an)); float al=dot(q,u), of=dot(q,vec2(u.y,-u.x)); float tip=r+.08+(.34+.10*G[i].z)*(1.-exp(-a*9.)); of+=.05*sin((al-r)*14.-a*9.)*(al-r)*2.;
    float w=.0075*(1.+2.*sat((tip-al)*1.5)); float on=smoothstep(r-.01,r+.02,al)*smoothstep(tip,tip-.16,al); vec3 h=hue(G[i].z,who)*exp(-a*4.2);
    c+=h*on*(exp(-of*of/(w*w))*1.5+.22*w/(abs(of)+w)*exp(-abs(of)*12.)); vec2 b=q-u*(tip+a*.35); c+=h*exp(-dot(b,b)*2600.)*2.5; c+=h*exp(-pow((d-r)*26.,2.))*exp(-pow((atan(q.x,q.y)-an)*6.,2.))*.9; }
  return c; }
void main(){
  vec2 p=(2.*(frag*res+jit)-res)/res.y; float k=E(KICK);
  horizonCam(vec3(.6*sin(T*.21),1.3-.05*k,0),1.35-.05*k); vec3 rd=ray(p);
  float hz=proj(vec3(0,0,4000.)).y; sunC=vec3(proj(ro+vec3(0,sunK.y/foc,1.)*60.).xy,0); vec3 c;
  if(rd.y>0.) c=heaven(p,hz,space);
  else if(gap>0.&&gap>90.) c=heaven(p,hz,1.);
  else { float t=-ro.y/min(rd.y,-1e-4); vec2 w=ro.xz+rd.xz*t; float e=.06, side=w.x<0.?-1.:1.;
    float rag=gap>0.?(fbm(vec2(w.y*.45+side*9.,T*.6))-.5)*min(gap,2.2)*.8:0., shore=gap+rag, off=abs(w.x)-shore; bool open=gap>0.&&off<0.;
    w.x-=side*gap; vec2 q=w*.8+vec2(0,at(TRAVEL,T)*1.3);
    #define W(u) (vn(u)+.5*vn(u*2.3+T*.7)+.22*vn(u*6.1-T))
    float a=W(q); if(open){                                          // the sea has parted: its two cliffs, falling away into the stars
      float sd=rd.x<0.?-1.:1., tw=max(gap+(fbm(vec2((ro.z+rd.z*gap/max(abs(rd.x),.002))*.45+sd*9.,T*.6))-.5)*min(gap,2.2)*.8-sd*ro.x,.02)/max(abs(rd.x),1e-4); vec3 h=ro+rd*tw; float dp=max(-h.y,0.);
      float fl=fbm(vec2(h.z*2.6,h.y*.55+T*2.6+dp*.3)), fine=vn(vec2(h.z*11.,h.y*1.3+T*6.)); c=heaven(p,hz,1.);
      vec3 wc=mix(vec3(.05,.010,.008),vec3(.95,.34,.13),pow(fl,2.4)*1.5+.22*fine*fl)*(.45+.6*E(LOUD))+vec3(1.,.55,.28)*exp(-dp*3.5)*.55; c=mix(c,wc,exp(-dp*.24)*exp(-tw*.012)*(1.-smoothstep(25.,85.,gap)));
    } else { vec2 g=vec2(W(q+vec2(e,0))-a,W(q+vec2(0,e))-a)/e*(.1+.11*E(BASS)); g*=exp(-t*.03);
    vec3 n=normalize(vec3(-g.x,1.,-g.y)), r=reflect(rd,n); r.y=abs(r.y)+.001; vec2 rp=proj(ro+r*80.).xy; float fr=.1+.9*pow(1.-max(dot(-rd,n),0.),3.);
    c=(heaven(rp,hz,space)+flares(rp)*3.)*fr;
    c=mix(c,dusk(0.)*1.2*(1.-space),1.-exp(-t*.02));
    if(gap>0.){ c+=vec3(1.,.5,.24)*exp(-off*2.4)*(.35+.9*fbm(w*2.2+T))*.8*min(gap*2.,1.)*exp(-t*.02); c=mix(c,heaven(p,hz,1.),smoothstep(25.,85.,gap)); } } }
  c+=flares(p);
  // debris in orbit, thrown out by the guitars
  for(int i=0;i<70;i++){ float s=float(i), h=h1(s*1.3), an=s*2.4+T*(.16+.12*h)*(1.); float R=7.4+3.2*h1(s*3.1)+1.2*E(HEAVY)*h; R*=1.-pow(fallIn(),1.5)*.985; an+=fallIn()*fallIn()*5.;
    vec3 w=vec3(cos(an)*R,mix(3.6+(h-.5)*1.3,1.3+(sunK.x+sunK.y+.03)*10.,fallIn())+cos(an)*2.1*(1.-fallIn()),14.+sin(an)*R*.75); vec3 q=proj(w); if(q.z<1.) continue;
    vec2 d=rot(T*(h-.5)*2.+s)*(p-q.xy)*q.z/foc; vec2 b=abs(d)-vec2(.05+.28*h*h,.12+.85*h1(s*7.7)*h)*(1.-.9*fallIn()); float dist=max(b.x,b.y); bool front=q.z<14.||length(q.xy-sunC.xy)>sunR()+.05;
    if(front){ float cv=smoothstep(.012,-.012,dist); vec2 td=normalize(sunC.xy-q.xy); float edge=exp(-abs(dist)*38.); 
      c=mix(c,vec3(.008,.005,.007),cv); c+=mix(BLOOD,WARM,.4)*edge*(.16+.6*E(HEAVY)*step(.4,h)); } }
  // sparks rising with cymbals
  for(int l=0;l<3;l++){ float f=float(l); vec2 g=p*(5.+4.*f)+vec2(sin(T*.5+f)*.6,-T*(1.1+.5*f)); vec2 id=floor(g); float h=h2(id+f*17.); vec2 o=fract(g)-.5-(vec2(h1(h*91.),h1(h*37.))-.5)*.7; c+=WARM*step(.86,h)*exp(-dot(o,o)*(260.))*(.3+1.5*E(HAT)+E(CRASH))*(1.-fallIn())*(1.-.6*space); }
  { vec2 q=p-sunC.xy; float d=length(q), f=fallIn(); if(f>0.) c+=mix(vec3(1.,.6,.3),vec3(.85,.92,1.),f)*(f*f*.010/(d*d+.004)+pow(f,3.)*.03/(d+.03)); }        // what is left of it burns hotter as it shrinks
  col=vec4(c*weight,1); }
