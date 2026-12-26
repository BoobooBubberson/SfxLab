// The ember, a light pulled up by each note and sinking when nothing holds it. It lives in the harp only.
vec3 emberPos(float t);          // each world says where its ember is
float emberFlow();               // and how fast the world streams past it
vec3 drawEmber(vec2 p, vec3 tint, int ch, int on, float side){
  vec3 c=vec3(0); vec3 last=vec3(0); float now=E(TRAVEL);
  for(int i=0;i<72;i++){ float t=T-float(i)*.02; if(t<0.) break;
    vec3 w=emberPos(t); if(side!=0.){ w=emberPos(t); w.x+=side; }
    w.z-=(now-at(TRAVEL,t))*emberFlow();
    vec3 s=proj(w); if(s.z<.5) break;
    float age=float(i)/72.;
    if(i>0){ float d=seg(p,last.xy,s.xy), w2=.022/s.z*(1.2-age); c+=tint*exp(-d*d/(w2*w2))*(1.-age)*(1.-age)*.9*(.25+at(on,t)); }
    else c+=glow(length(p-s.xy),s.z,.16*(1.+.7*E(on)),tint)*(.35+1.1*E(on));
    last=s; }
  return c; }
