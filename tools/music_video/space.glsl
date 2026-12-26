// Open space: stars on a grid in three dimensions, so any direction can be asked for, and a band of haze.
float h3(vec3 p){ p=fract(p*vec3(.1031,.1030,.0973)); p+=dot(p,p.yxz+33.33); return fract((p.x+p.y)*p.z); }
vec3 stars(vec3 d){ vec3 c=vec3(0);
  for(int l=0;l<3;l++){ float K=18.+17.*float(l); vec3 s=d*K, id=floor(s); float h=h3(id+float(l)*71.); if(h<.885) continue;
    vec3 o=vec3(h3(id+5.),h3(id+17.),h3(id+29.))-.5; vec3 e=normalize(id+.5+o*.7)-d; float m=dot(e,e)*K*K, b=h3(id+43.); float tw=.8+.2*sin(T*(1.5+3.*b)+b*80.);
    c+=mix(vec3(1.,.74,.5),vec3(.62,.78,1.),h3(id+59.))*(exp(-m*(380.-90.*float(l)))*(.22+4.2*b*b*b*b)+exp(-m*30.)*.10*b*b*b)*tw; }
  float band=dot(d,normalize(vec3(.42,.86,-.28))); float n=fbm(d.xy*3.1+d.z*1.7), n2=fbm(d.yx*6.3-d.z*2.9+7.);
  c+=(vec3(.10,.07,.16)*n+vec3(.17,.08,.06)*n2*n2)*exp(-band*band*9.)*.75*smoothstep(.15,.7,n+.25*n2)+vec3(.004,.004,.010); return c; }
vec3 spaceDir(vec2 q){ return normalize(vec3(q,1.35)); }              // seen from the finale's camera, the sun at the centre
