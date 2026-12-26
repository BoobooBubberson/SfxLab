void main(){
  vec2 p=(2.*(frag*res+jit)-res)/res.y; float z;
  horizonCam(vec3(0,1.15+.05*sin(T*.4)+1.75*storm+.22*storm*sin(T*1.3)-.12*storm*E(KICK),0),1.55);
  vec3 c=waterWorld(p,z);
  col=vec4(c*weight,1); }
