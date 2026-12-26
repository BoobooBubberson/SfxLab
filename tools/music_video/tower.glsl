// The climb: a shaft of rings, one for each half beat, shaped by what was played in it. It cracks and reddens on the way.
const float HB=.2272727; 
vec2 bend(float z){ return vec2(sin(z*.045)*2.1,cos(z*.037)*1.7); }
float zc(){ return T*7.; }
vec3 tracerAt(int i, float a){ float z=1.6+a*34., an=(G[i].z-.5)*4.6*(G[i].w<.5?1.:-1.)+(G[i].w<.5?0.:PI)+a*.9; return vec3(bend(zc()+z)+vec2(sin(an),cos(an))*mix(2.7,2.2,sat(a*2.)),z); }
void main(){
  vec2 p=(2.*(frag*res+jit)-res)/res.y; float Z=zc();
  vec2 b0=bend(Z); camera(vec3(b0,0),vec3(bend(Z+11.),11.),.12*sin(T*.21)+.02*E(SNARE),1.25); vec3 rd=ray(p);
  vec3 c=vec3(0);
  { vec3 s=proj(vec3(bend(Z+62.),62.)); float sr=.13+.05*mood; vec3 bg=mix(vec3(.02,.03,.07),vec3(.09,.012,.012),mood); c=bg*exp(-length(p-s.xy)*1.2);
    c+=blackSun(p-s.xy,.13+.05*mood+.01*E(BASS),c,mix(vec3(1.,.55,.3),BLOOD,mood),1.+E(CRASH)); }
  float sp=7.*HB; float first=floor(Z/sp)+1.; vec3 sc=proj(vec3(bend(Z+62.),62.)); float sunMask=smoothstep(.12+.05*mood,.17+.05*mood,length(p-sc.xy));
  // rails along the shaft, lit in pulses the bass sends down them
  for(int i=0;i<26;i++){ float z=.6*pow(1.17,float(i)), z2=z*1.17; for(int k=0;k<8;k++){ float an=float(k)*PI/4.+T*.05; vec2 o=vec2(sin(an),cos(an))*3.75; vec3 a=proj(vec3(bend(Z+z)+o,z)), b=proj(vec3(bend(Z+z2)+o,z2)); float d=seg(p,a.xy,b.xy), w=.0012+.016/a.z; float pl=at(BASS,T-z*.02);
    c+=mix(vec3(.12,.3,.9),BLOOD,mood)*(exp(-d*d/(w*w))*.8+.05*w/(d+w))*(.25+.45*pl*(1.-.8*mood))*exp(-z*.05)*sunMask; } }
  for(int i=0;i<40;i++){ float id=first+float(i), z=id*sp-Z; if(z<.3) continue;
    vec3 h=ro+rd*(z/rd.z); vec2 q=h.xy-bend(id*sp); float an=atan(q.x,q.y), d=length(q);
    float when=T-float(i)*.0;                                   // rings answer now, the near ones first
    float beat=mod(id,2.); float seed=h1(id);
    float k=at(KICK,T-z*.012), sn=at(SNARE,T-z*.012);
    float sides=floor(3.+mod(id,8.)*.0+5.*(1.-mood)+seed*2.); float pa=PI*2./sides; float aa=an+id*.13+T*.1*(beat*2.-1.);
    float poly=cos(floor(.5+aa/pa)*pa-aa)*d; float dd=mix(d,poly,.35+.65*mood);
    float sb=specAt(4.+40.*abs(fract(an/PI/2.+id*.07)*2.-1.),T-z*.02);
    float R=3.3-.55*(1.-.45*mood)*k*exp(-z*.05)-.28*sb*(.4+mood)+mood*.6*(seed-.5);
    // the melody runs down the wall as a bulge in the rings, at the angle of its note
    float tl=T-z*.022, ml=at(MELA,tl)*exp(-z*.03); float ma=(at(MEL,tl)-.5)*4.6; float da=abs(mod(an-ma+PI,2.*PI)-PI); float bump=ml*exp(-da*da*9.); R-=.95*bump;
    float gap=smoothstep(.0,.05,abs(fract(aa/PI/2.*(2.+floor(seed*4.)))-.5)-.06-.16*mood*seed);
    float w=.03+.05*beat*k; float x=abs(dd-R);
    float fog=exp(-z*.05)*smoothstep(1.2,6.,z)*mix(1.,sunMask,smoothstep(30.,50.,z));
    vec3 t=mix(mix(vec3(.15,.42,1.),vec3(.95,.45,.2),seed*seed),mix(BLOOD,vec3(1.,.35,.08),seed),mood);
    float bright=.6-.08*mood+(.5*k*beat+.6*sn*(1.-beat))*(1.-.95*mood)+.8*(1.-.6*mood)*sb*sb;
    c+=t*(exp(-x*x/(w*w))*1.4+.02/(x+.035)*(.45+.25*k*(1.-mood)))*max(gap,bump)*fog*bright*(1.+.5*bump*(1.-mood)); c+=hue(at(MEL,tl),0.)*exp(-x*x/(w*w))*bump*fog*1.3*(1.-.5*mood);
    // splinters between the rings: the lead's sparks
    float sx=an*13.; float cell=floor(sx); float hs=h2(vec2(cell,id)); vec2 sd=vec2(fract(sx)-.5,(d-1.2-2.*hs)*5.); c+=mix(WARM,BLOOD,mood)*step(.88,hs)*exp(-dot(sd,sd)*40.)*fog*(E(HAT)*1.3+.15); }
  c+=drawTracers(p,60.,1.-.45*mood);
  col=vec4(c*weight,1); }
