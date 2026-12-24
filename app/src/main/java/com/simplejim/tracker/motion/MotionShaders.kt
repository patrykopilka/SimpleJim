package com.simplejim.tracker.motion

// The OpenGL ES 3.0 programs of the 3D figures. Copied from the web version by tools/shaders.js, so both look the same.

private const val LIGHT = """uniform vec3 tone[12]; uniform vec3 deep[12]; uniform vec3 high[12]; uniform float dark; out vec4 color;
float hash(vec2 p){ p=fract(p*vec2(123.34,456.21)); p+=dot(p,p+45.32); return fract(p.x*p.y); }
float noise(vec2 p){ vec2 i=floor(p), f=fract(p); f=f*f*(3.-2.*f); return mix(mix(hash(i),hash(i+vec2(1,0)),f.x),mix(hash(i+vec2(0,1)),hash(i+vec2(1,1)),f.x),f.y); }
// One soft lamp from the upper left, one weak one from the right, and light from the sky.
vec3 lit(vec3 n, vec3 c, vec3 shade, vec3 shine, float occ, float gloss){
  n=normalize(vec3(n.xy,max(n.z,.03))); vec3 k=normalize(vec3(-.45,.62,.66)), f=normalize(vec3(.75,.1,.5)); float d=dot(n,k)*.5+.5; d*=d; float s=max(dot(n,f),0.)*.22+(n.y*.5+.5)*.16;
  float l=clamp(d*.92+s,0.,1.25)*occ; vec3 hv=normalize(k+vec3(0,0,1)); float sp=pow(max(dot(n,hv),0.),26.)*gloss*occ, rim=pow(1.-n.z,3.)*.22*(n.y*.5+.6);
  vec3 r=mix(shade,c,smoothstep(.16,.92,l)); r=mix(r,shine,smoothstep(.85,1.2,l)*.6+sp); return mix(r,shine,rim*occ); }
"""

/** Rounds the 5 by 5 net of each muscle into a smooth belly. */
internal const val MUSCLE_POINTS = """#version 300 es
precision highp float; precision highp int;
layout(location=0) in vec2 g; uniform highp sampler2D net; uniform mat4 view; uniform mat3 turn;
out vec3 vN; out vec3 vA; out vec3 vC; out vec2 vUV; flat out vec4 vK; flat out vec4 vE; out float vH;
vec4 basis(float t){ float a=t*t, b=a*t; return .5*vec4(-t+2.*a-b, 2.-5.*a+3.*b, t+4.*a-3.*b, b-a); }
vec4 slope(float t){ float a=t*t; return .5*vec4(-1.+4.*t-3.*a, -10.*t+9.*a, 1.+8.*t-9.*a, 3.*a-2.*t); }
vec3 at(int r,int i,int j){ return texelFetch(net, ivec2(clamp(i,0,4)*5+clamp(j,0,4), r),0).xyz; }
void main(){
  int r=gl_InstanceID; vK=texelFetch(net,ivec2(25,r),0); vE=texelFetch(net,ivec2(26,r),0);
  float U=g.x*4., V=g.y*4.; int i=min(3,int(U)), j=min(3,int(V)); float a=U-float(i), b=V-float(j);
  vec4 bu=basis(a), bv=basis(b), du=slope(a), dv=slope(b); vec3 p=vec3(0), Su=vec3(0), Sv=vec3(0);
  for(int m=0;m<4;m++){ vec3 c=vec3(0), d=vec3(0); for(int n=0;n<4;n++){ vec3 q=at(r,i+m-1,j+n-1); c+=q*bv[n]; d+=q*dv[n]; } p+=c*bu[m]; Su+=c*du[m]; Sv+=d*bu[m]; }
  Su*=4.; Sv*=4.;
  // Belly: fullest between the tendons, rounded across.
  float box=step(900.,vE.w), w=g.y*2.-1., x=g.x;
  float su=mix(.72,.35,box), bell=pow(max(sin(3.14159265*x),0.),su), across=pow(max(1.-w*w,0.),mix(.5,.4,box));
  float e=.012, bell2=pow(max(sin(3.14159265*min(x+e,1.)),0.),su), bell1=pow(max(sin(3.14159265*max(x-e,0.)),0.),su);
  float ac2=pow(max(1.-(w+.04)*(w+.04),0.),mix(.5,.4,box)), ac1=pow(max(1.-(w-.04)*(w-.04),0.),mix(.5,.4,box));
  float h=vK.z*bell*across-.0015; float hu=vK.z*(bell2-bell1)/(2.*e)*across, hv=vK.z*bell*(ac2-ac1)/.04;
  vec3 N=normalize(cross(Su,Sv)+vec3(1e-9)); N*=sign(vK.y);
  float lu=max(dot(Su,Su),1e-6), lv=max(dot(Sv,Sv),1e-6);
  vec3 G=Su/lu*hu+Sv/lv*hv; float gl=length(G); if(gl>1.6) G*=1.6/gl;
  vN=turn*normalize(N-G); vA=turn*(Su/sqrt(lu)); vC=turn*(Sv/sqrt(lv)); vUV=vec2(x,w); vH=bell*across;
  gl_Position=view*vec4(p+N*h,1);
}"""

/** Draws the fibres and tendons. */
internal const val MUSCLE_COLORS = """#version 300 es
precision highp float; precision highp int;
${LIGHT}in vec3 vN; in vec3 vA; in vec3 vC; in vec2 vUV; flat in vec4 vK; flat in vec4 vE; in float vH;
// Round cords lying side by side: x their height (0 in the furrow, 1 on top), y how steeply they rise across. w is the width of a pixel:
// the furrow is never narrower than that, so it stays a line and does not break up into dots.
vec2 cord(float f, float w){ float a=fract(f)-.5, d=.5-abs(a), e=min(.03+.75*w,.4), r=sqrt(d*d+e*e), b=max(.5-r,0.), h=sqrt(1.-3.7*b*b), low=sqrt(1.-3.7*(.5-e)*(.5-e)); return vec2(clamp((h-low)/(1.-low),0.,1.),-sign(a)*3.7*b/h*.5*d/r); }
void main(){
  int role=int(vK.x+.5); float u=vUV.x, w=vUV.y, seed=mod(vE.w,1000.), n=abs(vK.y), pen=vK.w, flat_=vE.w>900.?1.:0.;
  // Feathered muscles send their fibres out from a middle tendon.
  float x=w, half_=1.; if(pen>1.5){ x=abs(w); half_=sign(w); } float f=(x*.5+.5)*n + (pen>1.5? -u*n*1.1 : u*n*.42*pen);
  f+=(noise(vec2(f*.35+seed,u*4.))-.5)*mix(1.1,.2,flat_)+(noise(vec2(f*.9+seed*2.,u*9.))-.5)*mix(.34,.1,flat_);
  // Three sizes of fibre: bundles, the strands inside each bundle and hair-fine lines. Each fades out before it gets thinner than a pixel.
  vec2 step_=n*(vec2(dFdx(w),dFdy(w))*.5*half_+vec2(dFdx(u),dFdy(u))*(pen>1.5?-1.1:.42*pen)); float fw=abs(step_.x)+abs(step_.y)+1e-4, v1=1.-smoothstep(.2,.62,fw), v2=1.-smoothstep(.055,.2,fw), v3=1.-smoothstep(.018,.075,fw);
  float id=floor(f), own=hash(vec2(id,seed)), next=hash(vec2(id+(fract(f)>.5?1.:-1.),seed));
  vec2 big=cord(f,fw), mid=cord(f*4.+noise(vec2(f*2.+seed,u*7.))*1.1,fw*4.), hair=cord(f*13.+noise(vec2(f*5.+seed,u*16.))*1.6,fw*13.);
  // Furrows open and close along their length, and some are deeper than others.
  float deepness=mix(.3,1.3,hash(vec2(floor(f+.5),seed+7.)))*mix(.65,1.15,noise(vec2(floor(f+.5)*1.7+seed,u*5.)));
  deepness*=role==0?.72:1.; float furrow=pow(1.-big.x,1.8)*deepness, thin=pow(1.-mid.x,1.5), hairs=1.-hair.x;
  // Pale tendon at both ends, running a little way in between the fibres.
  float edge=.07*(noise(vec2(f*1.3+seed,3.))-.3)+.05*(own-.5)+.04*(1.-big.x), t0=vE.x, t1=vE.y, ten=1.-smoothstep(t0*.55,t0+.05,u-edge*step(.001,t0)); ten=max(ten,smoothstep(1.-t1-.05,1.-t1*.45,u+edge)); if(pen>1.5) ten=max(ten,(1.-smoothstep(.02,.07,abs(w)))*.6);
  if(role==3) ten=1.; float meat=1.-ten, k=mix(.3,1.,meat);
  vec3 across=normalize(vC)*half_, along=normalize(vA);
  vec3 nn=normalize(normalize(vN)+across*k*-(big.y*.62*deepness*v1+mid.y*.3*v2+hair.y*.2*v3));
  float occ=mix(.55,1.,smoothstep(.0,.45,vH))*(1.-min(furrow*.8,.85)*v1*k)*(1.-thin*.6*v2*k)*(1.-hairs*.26*v3*k);
  vec3 c=tone[role], s=deep[role], h=high[role];
  if(role!=3){
    // Every bundle has a tone of its own; the working muscles are richer in the furrows and fill with colour as they work.
    float on=role==0?.55:1.; c=mix(c,s,on*(.16+.2*own*v1+.10*(1.-vE.z))); c=mix(c,h,on*.16*(1.-own)*v1*big.x);
    c=mix(c,s,on*clamp(furrow*.75*v1+thin*.45*v2+hairs*.14*v3,0.,.8));
  }
  vec3 tc=mix(tone[3],tone[role],role==0?.35:.18), ts=mix(deep[3],s,.4); c=mix(c,tc,ten*.85); s=mix(s,ts,ten*.8);
  // Wet sheen: a narrow band of light that runs across the fibres, broken up by them.
  vec3 to=normalize(vec3(-.45,.62,.66)+vec3(0,0,1)); float ta=dot(normalize(along+nn*.12*(own-.5)),to), sheen=pow(max(1.-ta*ta,0.),18.)*max(dot(nn,to),0.);
  vec3 r=lit(nn,c,s,h,occ,mix(.10,.3,ten)); r=mix(r,h,clamp(sheen*sheen*.24*(.35+.65*big.x)*(.6+.4*mid.x*v2)*occ,0.,1.)); color=vec4(r,1);
}"""

/** Everything that is not a muscle. */
internal const val SOLID_POINTS = """#version 300 es
precision highp float; precision highp int;
layout(location=0) in vec3 p; layout(location=1) in vec3 n; layout(location=2) in float c; uniform mat4 view; uniform mat3 turn; out vec3 vN; flat out int vC; void main(){ vN=turn*n; vC=int(c+.5); gl_Position=view*vec4(p,1); }"""

/** Plain surfaces. */
internal const val SOLID_COLORS = """#version 300 es
precision highp float; precision highp int;
${LIGHT}in vec3 vN; flat in int vC; void main(){ float metal=vC==6?.6:vC>=7&&vC<=9?.12:vC>4?.1:.12; color=vec4(lit(normalize(vN),tone[vC],deep[vC],high[vC],vC==4?.84:1.,metal),1); }"""

/** The ground. */
internal const val FLOOR_POINTS = """#version 300 es
precision highp float; precision highp int;
layout(location=0) in vec3 p; uniform mat4 view; uniform mat4 lay; out vec2 q; out vec3 w; void main(){ q=p.xy; vec4 k=lay*vec4(p.x,0,p.y,1); w=k.xyz; gl_Position=view*vec4(mat3(1)*w,1); }"""

/** Soft shadows where the feet and plates stand. */
internal const val FLOOR_COLORS = """#version 300 es
precision highp float; precision highp int;
in vec2 q; uniform vec4 spots[16]; uniform vec2 size; uniform vec2 mid; uniform vec3 ground; uniform vec3 shadow; out vec4 color; void main(){ float r=length(q); float a=1.-smoothstep(.86,1.,r); vec2 p=mid+q*size; float s=0.; for(int i=0;i<16;i++){ vec4 k=spots[i]; if(k.z>0.){ vec2 d=(p-k.xy)/k.z; s=1.-(1.-s)*(1.-k.w*exp(-dot(d,d))); } } color=vec4(mix(ground,shadow,s*.75),a); }"""
