// The machine: a canyon of black slabs standing over the blood-red sea, open at its far end, where the sun is. The guitars drive
// the slabs, the kick drives us, the growl is the jaw. At OPEN the slabs come loose one after another, tip outwards and fall.
const float OPEN=278.1818, LAST=18.;
float zc(){ return at(TRAVEL,T)*4.2; }
float loose(){ return smoothstep(OPEN+.3,OPEN+5.2,T); }
vec3 tracerAt(int i, float a){ float sd=G[i].w<.5?(mod(float(i),2.)<.5?1.:-1.):(mod(float(i),2.)<.5?-1.:1.); return vec3(sd*(1.75-.3*a),mix(-1.7,1.7,G[i].z),1.8+a*26.); }
float jaw, heav, trav, lo; vec2 cellId;
float map(vec3 p){
  float z=p.z+trav, s=1.5, iz=floor(z/s), fz=mod(z,s)-s*.5, side=sign(p.x);
  float r=1e9, nb=fz<0.?-1.:1.;                                    // this slab and the nearer neighbour
  for(int k=0;k<2;k++){ float id=iz+float(k)*nb, z1=fz-float(k)*nb*s, zs=(id+.5)*s-trav; float h=h1(id*1.7+side*31.), h3=h1(id*.77+side*7.);
    float push=heav*(.35+.75*step(.5,h3))*.75*(1.-lo), wall=2.5+.9*h-push+6.*smoothstep(LAST-3.,LAST+2.,zs);
    float u=max(0.,T-OPEN-1.7*(1.-sat(zs/LAST))-.8*h3), hy=2.2+2.2*h;
    vec2 q=vec2(abs(p.x)-wall-2.,p.y-(h3-.5)*1.4);
    if(u>0.){ q-=vec2(.5*u+.55*u*u,-.75*u*u*u); q+=vec2(2.,hy); q=rot(-min(.10*u+.30*u*u,2.2)*(.7+.6*h))*q; q-=vec2(2.,hy); }     // hinged at the foot, then dropping
    vec3 d=abs(vec3(q,z1))-vec3(2.,hy,s*.5-.07-.18*h);
    r=min(r,length(max(d,0.))+min(max(d.x,max(d.y,d.z)),0.)-.02); }
  cellId=vec2(iz,side);
  float tx=.8, ix=floor(p.x/tx); vec3 t=vec3(mod(p.x,tx)-tx*.5,0,mod(z,1.5)-.75); float o=h2(vec2(ix,iz));
  float len=4.3-jaw*2.7-o*.8+11.*smoothstep(0.,.6,lo)+7.*smoothstep(LAST-4.,LAST+1.,p.z), tw=max(abs(t.x),abs(t.z));
  float d2=min((tw*.95+(len-p.y)*.28-.36),(tw*.95+(p.y+len+.2)*.28-.36))*.82;
  return min(r,d2); }
void main(){
  vec2 p=(2.*(frag*res+jit)-res)/res.y; trav=zc(); heav=E(HEAVY); lo=loose(); float gr=E(GROWL); jaw=(gr*(.35+.65*E(WOB))+.35*E(SCREAM))*(1.-lo);
  float k=E(KICK), sn=E(SNARE), f=mix(1.2-.1*k,1.55,lo);
  vec2 wob=vec2(.05*sin(T*.37),.02*sin(T*.6)+.012*sn*sin(floor(T*2.2)*9.))*(1.-lo); p+=wob;
  // the sea and sky beyond, seen by a camera that comes down to the water as the walls go
  horizonCam(vec3(0,mix(5.5,1.15+.05*sin(T*.4)+1.75*storm+.22*storm*sin(T*1.3)-.12*storm*k,lo),0),f);
  float zw; vec3 c=waterWorld(p,zw); float open=smoothstep(0.,.5,lo); c*=mix(.8,1.,open);
  vec3 seaRo=ro;
  // the canyon, same direction of view
  ro=vec3(.25*sin(T*.5)*(1.-lo),(.05*sin(T*.9)-.06*k)*(1.-lo),0); vec3 rd=ray(p);
  float t=.15, zmax=34.; vec3 gl=vec3(0); bool hit=false;
  if(lo<.999){ for(int i=0;i<150;i++){ vec3 q=ro+rd*t; if(q.z>LAST+4.||t>zmax) break; float d=map(q); if(d<.0025*t){ hit=true; break; }
      gl+=mix(BLOOD,vec3(1.,.3,.05),.4*h1(cellId.x))*exp(-max(d,0.)*15.)*.0030*(.25+1.7*heav*step(.45,h1(cellId.x*.77+cellId.y*7.)))*exp(-t*.07); t+=min(d*.62,.55); } }
  float sea=rd.y<0.?seaRo.y/-rd.y:1e5;                              // slabs that have dropped below the water are under it
  if(hit&&lo>.02&&t>sea*mix(3.,1.,sat(lo*2.))) hit=false;
  if(hit){ vec3 q=ro+rd*t; map(q); vec2 id=cellId; vec2 e=vec2(.004,0); vec3 n=normalize(vec3(map(q+e.xyy)-map(q-e.xyy),map(q+e.yxy)-map(q-e.yxy),map(q+e.yyx)-map(q-e.yyx)));
    vec3 l=normalize(vec3(0,sunK.y*20.,60.)-q); float df=max(dot(n,l),0.); vec3 h=normalize(l-rd); float sp=pow(max(dot(n,h),0.),38.), rim=pow(1.-max(dot(n,-rd),0.),4.);
    float gr2=.75+.5*fbm(q.yz*vec2(3.,1.2)+q.x*2.+vec2(0,trav*1.2));
    vec3 a=vec3(.0025,.002,.003)*gr2; a+=BLOOD*(df*(.012+.05*lo)+sp*.55*gr2+rim*(.05+.1*lo))*(.4+.9*E(LOUD));
    a+=vec3(.55,.7,1.)*pow(max(dot(n,-rd),0.),2.)*sn*.10*exp(-t*.14)*gr2;
    for(int i=leadRange.x;i<leadRange.y;i++){ float g=T-G[i].x; if(g<0.||g>.6) continue; vec3 v=tracerAt(i,g)-q; float d2=dot(v,v); a+=hue(G[i].z,G[i].w)*max(dot(n,v)/sqrt(d2),0.)/(1.+d2*2.2)*exp(-g*3.)*smoothstep(0.,.07,g)*.24*gr2*(1.-lo); }
    float seam=smoothstep(.05,.0,abs(fract(q.y*.9+h1(id.x)*4.)-.5))*step(.55,h1(id.x*2.3+id.y)); a+=mix(BLOOD,vec3(1.,.35,.05),heav)*seam*(.03+2.1*heav)*(.35+.65*h1(id.x*5.1+id.y))*(1.-lo);
    c=mix(a,vec3(.10,.010,.005)*(.3+.9*E(LOUD)),(1.-exp(-t*t*.0022))*(1.-.6*lo)); zw=t; }
  c+=gl*(1.-lo);
  c+=drawTracers(p,hit?t:1e4,1.-lo);
  c+=BLOOD*E(SCREAM)*.10*(1.-exp(-dot(p,p)*.6))*(1.-lo);
  col=vec4(c*weight,1); }
