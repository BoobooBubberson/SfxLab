// Inside a harp of light: one string for each semitone the nylon guitar plays. The voices are the curtains behind it.
vec3 emberPos(float t){ return vec3(sin(t*.23)*1.1,-2.+4.4*at(EMBER,t),1.4*cos(t*.23)); }
float emberFlow(){ return 0.; }
void main(){
  vec2 p=(2.*(frag*res+jit)-res)/res.y;
  float a=T*.06; vec3 o=vec3(sin(a)*5.6,.5*sin(T*.11),-cos(a)*5.6);
  camera(o,vec3(0,.2*sin(T*.17),0),.04*sin(T*.13),1.45);
  if(dive>0.){ // over the top and straight down: the floor rings become the mouth of the shaft, the strings its rails
    vec3 in_=normalize(vec3(-o.x,0,-o.z)); float an=dive*PI*.5; ro=vec3(o.x,0,o.z)*(1.-dive)+vec3(0,mix(o.y,4.2,smoothstep(0.,.7,dive))-5.*dive*dive*dive*dive,0); cf=normalize(in_*cos(an)-vec3(0,sin(an),0)); cu=normalize(in_*sin(an)+vec3(0,cos(an),0)); cr=normalize(cross(cu,cf)); foc=mix(1.45,1.25,dive); }
  vec3 rd=ray(p);
  float sky=.5+.5*rd.y; vec3 c=mix(vec3(.012,.02,.05),vec3(.045,.02,.07),sky);
  float th=atan(rd.x,rd.z);
  for(int k=0;k<3;k++){ float f=float(k); vec2 cd=normalize(rd.xz); float w=fbm(cd*1.5+vec2(f*5.+T*.03,T*.05+f)); float y=(rd.y-(w-.5)*1.1-.12*f+.1);
    float fold=.55+.45*sin(floor(34.)*th+w*26.+f*2.); vec3 t=k==0?vec3(.05,.55,.5):k==1?vec3(.3,.2,.85):vec3(.8,.25,.35);
    c+=t*fold*exp(-y*y*(y>0.?5.:26.))*(.035+.27*(k==2?E(VOICE):E(OOH))); }
  // strings: vertical lines, met in plan view
  vec2 r2=normalize(rd.xz); float inv=1./max(length(rd.xz),1e-3);
  for(int s=0;s<29;s++){
    float u=float(s)/28., an=u*PI*2.*.93+.4; vec2 q=vec2(sin(an),cos(an))*(3.9+.5*sin(u*17.));
    vec2 d=q-ro.xz; float along=dot(d,r2); if(along<.4) continue; float z=along*inv; float y=ro.y+rd.y*z;
    float v=nyl(s,T); float shape=cos(y*.42)*cos(y*.42); 
    float off=v*.13*shape*sin(T*(46.+float(s)*2.3)+y*1.5);
    float dist=abs(dot(d,vec2(-r2.y,r2.x))+off); float w=.0065+.011*v*shape;
    vec3 t=mix(vec3(.25,.55,1.),WARM,sat(u*1.15)); float fog=exp(-max(z-3.,0.)*.12)*exp(-y*y*.035);
    c+=t*(exp(-dist*dist/(w*w))*(.32+2.2*v)+.03*v*smoothstep(.2,3.2,z)/(dist+.03))*fog;
    // the pluck itself, a bead that runs down the string
    for(int k=0;k<1;k++){ float yb=2.7-6.*(1.-pow(v,.28)); float dy=y-yb; c+=t*exp(-(dist*dist+dy*dy)*170.)*v*3.2*fog; } }
  // a floor of dark glass with the ocarina's rings in it
  if(rd.y<0.){ float t=(-2.9-ro.y)/rd.y; vec2 w=ro.xz+rd.xz*t; float d=length(w); vec3 f=vec3(0);
    for(int i=noteRange.x;i<noteRange.y;i++){ vec4 n=N[i]; float g=T-n.x; if(g<0.||g>8.) continue; float r=g*1.3; f+=mix(vec3(.4,.7,1.),WARM,.5+.5*sin(n.z))*exp(-pow((d-r)/.05,2.))*exp(-g*.5)*n.w; }
    f+=vec3(.2,.35,.8)*exp(-pow((d-2.6)/.03,2.))*.25; if(dive>0.) for(int k=0;k<6;k++) f+=vec3(.2,.45,1.)*exp(-pow((d-.5-float(k)*.75)/.03,2.))*dive*.9; float ref=exp(-t*.02); c=c*mix(1.,.38,sat(t<60.?1.-t/60.:0.))+f*exp(-t*.07)*.8; }
  c+=drawEmber(p,WARM,EMBER,LEAD,0.);
  col=vec4(c*weight,1); }
