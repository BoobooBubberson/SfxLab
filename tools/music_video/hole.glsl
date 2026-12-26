// What the sun became. Every ray is followed through curved space (Schwarzschild), so the stars bend round the hole and the far
// side of the disc shows over and under it. It grows from nothing out of the point the sun fell into.
const float BORN=401.3;
void main(){
  vec2 p=(2.*(frag*res+jit)-res)/res.y; float a=T-BORN, M=smoothstep(0.,2.2,a), feed=smoothstep(.25,3.2,a), glide=smoothstep(0.,6.5,a);
  vec2 q=p-vec2(0,(sunK.x+sunK.y)*(1.-glide));
  float D=mix(20.,13.,glide); vec3 x=vec3(0,0,-D), v=spaceDir(q), n=normalize(vec3(-.20,1.,-.17-.05*glide)), e1=normalize(cross(n,vec3(0,0,1))), e2=cross(n,e1);
  float hh=dot(cross(x,v),cross(x,v)), thru=1.; vec3 c=vec3(0); bool gone=false;
  float R0=2.75*M, R1=max(R0+.01,M*mix(2.9,9.6,feed));
  for(int i=0;i<230;i++){ float r2=dot(x,x), r=sqrt(r2); if(r<M*1.01){ gone=true; break; } if(r>26.&&dot(x,v)>0.) break;
    float h=r*mix(.05,.085,sat((r-3.*M)/6.)); vec3 y=x; v+=-1.5*M*hh*x/(r2*r2*r)*h; x+=v*h;
    float s0=dot(y,n), s1=dot(x,n); if(s0*s1<0.&&feed>0.){ vec3 u=mix(y,x,s0/(s0-s1)); float rr=length(u); if(rr>R0&&rr<R1){
        float an=-(T-395.)*5.5*pow(rr,-1.5)*1.6; vec2 f=rot(an)*vec2(dot(u,e1),dot(u,e2)); float k=(rr-R0)/max(R1-R0,.01);
        float g=fbm(f*1.15), g2=fbm(f*3.1+4.), ring=.55+.45*vn(vec2(rr*5.,3.)); float dens=smoothstep(0.,.08,k)*pow(1.-k,1.3)*(.25+1.5*g*g2*2.2)*ring;
        vec3 orb=normalize(cross(n,u))*sqrt(.5*M/rr); float beam=pow(1./(1.+dot(orb,normalize(v))*1.25),3.2)*sqrt(max(1.-M*1.4/rr,.05));
        vec3 t=mix(vec3(1.,.86,.66),mix(vec3(1.,.46,.13),vec3(.65,.10,.03),sat(k*1.5-.5)),sat(k*2.6)); c+=thru*t*dens*beam*2.6*feed; thru*=1.-sat(dens*.9); } } }
  if(!gone) c+=thru*stars(normalize(v));
  // the moment it is born: the point flares, and a thin ring runs out
  float d=length(q), fl=exp(-a*2.6); c+=vec3(.85,.92,1.)*fl*(.010/(d*d+.004)+.03/(d+.03))*(gone&&M>.3?0.:1.); float w=.012+.03*a; c+=vec3(1.,.72,.48)*exp(-pow((d-a*.95)/w,2.))*exp(-a*1.5)*.55*step(0.,a);
  col=vec4(c*weight,1); }
