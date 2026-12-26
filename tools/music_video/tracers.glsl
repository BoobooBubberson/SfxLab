// Guitar notes as tracers: each is fired down the tunnel at its onset, on a course set by its pitch.
vec3 tracerAt(int i, float a);
vec3 drawTracers(vec2 p, float zmax, float gain){ vec3 c=vec3(0);
  for(int i=leadRange.x;i<leadRange.y;i++){ float a=T-G[i].x; if(a<0.||a>1.1) continue; float a2=max(a-.05-min(G[i].y,.25)*.35,0.);
    vec3 s1=proj(tracerAt(i,a)), s0=proj(tracerAt(i,a2)); if(s0.z>zmax+1.||s1.z<.4) continue; float d=seg(p,s0.xy,s1.xy), w=.045/max(s1.z,1.2);
    c+=hue(G[i].z,G[i].w)*(exp(-d*d/(w*w))*2.2+.16*w/(d+w))*exp(-a*2.6)*gain; }
  return c; }
