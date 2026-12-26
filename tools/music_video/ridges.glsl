// Night flight over ridgelines. The lines drift slowly towards us; the sound goes through them the other way, as a wave. The nearest
// line stands at what is playing now, every line behind it at a moment earlier, so the whole valley moves with each sound.
// Bass in the valley, treble on the heights, left channel left and right channel right; the lead runs down the middle.
const float SP=.46, NEAR=2.5, WAVE=20., DRIFT=.55;                   // line spacing, where the sound enters, its speed, the lines' own
float fold(float b){ return 1.5+abs(mod(b-1.5+58.,116.)-58.); }            // past the last band the spectrum runs back again
// height of the land at x for the moment `when`; lead: the share of it that is the melody
float land(float x, float when, out float lead){
  float ax=sqrt(x*x+.06)-.245, valley=smoothstep(.55,3.3,ax), b=fold(1.5+ax*8.6); int ch=x<0.?0:1;
  float v=ridgeAt(ch,b,when); if(ax<.5) v=mix(.5*(v+ridgeAt(1-ch,b,when)),v,smoothstep(0.,.5,ax));
  float m=(x+2.1)/4.2; lead=m<=0.||m>=1.?0.:ridgeAt(2,m*63.,when)*smoothstep(0.,.05,m)*smoothstep(1.,.95,m);
  return (.20+1.55*valley)*v+.10*valley+.20*at(KICK,when)*exp(-ax*ax*.5)+(.32+.5*sat(m))*lead*(1.-.55*valley); }
void main(){
  vec2 p=(2.*(frag*res+jit)-res)/res.y;
  horizonCam(vec3(0,2.1+.3*sin(T*.13),0),1.5); { float a=turn*PI*.5; vec2 q=vec2(0,sunK.x); p=rot(-a)*(p-q*(1.-turn))+q; }
  float hz=sunK.x; vec2 ph=rot(-sway())*p; float up=ph.y-hz, px=ph.x, y0=ph.y;
  vec3 base=mix(vec3(.02,.05,.13),vec3(.13,.02,.05),mood);
  vec3 c=mix(base*2.6,vec3(.003,.005,.014),1.-exp(-max(up,0.)*1.7));
  vec2 g=p*46.+vec2(T*.12,0); float s=h2(floor(g)); vec2 so=fract(g)-.5-(vec2(h1(s*91.),h1(s*57.))-.5)*.6;
  c+=vec3(.7,.8,1.)*step(.95,s)*exp(-dot(so,so)*90.)*(.25+.8*E(HAT)*step(.98,s));
  float av=E(VOICE)+E(OOH); float au=fbm(vec2(p.x*1.3+T*.05,T*.08)); c+=mix(vec3(.05,.5,.42),vec3(.5,.1,.4),au)*exp(-pow((up-.55-.5*(au-.5))*3.,2.))*(.05+.45*av)*(.6+.4*sin(p.x*22.+au*18.));
  if(sunK.z>.004) c+=blackSun(ph-vec2(0,hz+sunK.y),sunK.z+.012*E(BASS)*step(.29,sunK.z),c,mix(vec3(1.,.5,.25),BLOOD,mood),.6+E(LOUD)+E(CRASH));
  float top=-9., tr=SP-mod(T*DRIFT,SP); vec3 lc=vec3(0);
  for(int i=0;i<72;i++){
    float z=1.55+float(i)*SP+tr, when=T-max(z-NEAR,0.)/WAVE;
    float k=foc/z, x=px/k, pk, pk2, g2=rise*1.12*exp(-z*.032), hgt=land(x,when,pk)*g2;
    float y=hz+(hgt-ro.y+.12)*k, w=.0021+.0034*k, fade=exp(-z*.06)*smoothstep(1.6,2.7,z);
    if(y>top){ float sl=(land(x+.02,when,pk2)*g2-hgt)/.02, d=(y0-y)/sqrt(1.+sl*sl), vis=smoothstep(top-.002,top+.002,y0);
      float l=exp(-d*d/(w*w))+.16*exp(-abs(d)/(w*7.));
      vec3 tint=mix(mix(vec3(.12,.38,1.),vec3(.55,.25,1.),mood),mix(WARM,BLOOD,mood),sat(hgt*1.05-.5*pk));
      lc+=(tint*(.42+1.25*min(hgt,1.4)+at(SNARE,when)*.9+at(CRASH,when)*.35)+hue(sat((x+2.1)/4.2)*.85,0.)*pk*1.15*rise)*l*vis*fade;
      if(y0<y){ float in_=y-y0; c=mix(c,base*.32*exp(-in_*5.)+tint*.035*exp(-in_*16.)+hue(sat((x+2.1)/4.2)*.85,0.)*pk*.05*exp(-in_*9.)*fade,vis); }
      top=max(top,y); } }
  c+=lc;
  col=vec4(c*weight,1); }
