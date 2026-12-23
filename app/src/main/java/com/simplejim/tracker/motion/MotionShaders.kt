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
void main(){
  int role=int(vK.x+.5); float u=vUV.x, w=vUV.y, seed=mod(vE.w,1000.), n=abs(vK.y), pen=vK.w, lines=n;
  // Feathered muscles send their fibres out from a middle tendon.
  float x=w, lean=0.; if(pen>1.5){ x=abs(w); lean=-1.; } float f=(x*.5+.5)*lines + (pen>1.5? -u*lines*1.1 : u*lines*.42*pen);
  float wave=(noise(vec2(f*.35+seed,u*4.))-.5)*(vE.w>900.?.2:1.1); f+=wave;
  float fw=fwidth(f)+1e-4, vis=1.-smoothstep(.16,.5,fw), v2=1.-smoothstep(.05,.2,fw), v3=1.-smoothstep(.02,.085,fw);
  float phase=6.2831853*f, bundle=.5+.5*cos(phase), groove=bundle*bundle*bundle, fine=noise(vec2(f*4.+seed*3.,u*6.)), finer=noise(vec2(f*11.+seed,u*14.));
  // No two fibres are alike: each groove has its own depth, and thin strands run inside every bundle.
  float own=.45+.75*hash(vec2(floor(f+.5),seed)), strand=6.2831853*(f*3.+.8*fine); groove*=own; float thin=.5+.5*cos(strand), slope=-sin(phase)*bundle*1.6*own;
  // Pale tendon at both ends, running a little way in between the fibres.
  float edge=.05*(noise(vec2(f*1.3+seed,3.))-.3)+.035*bundle, t0=vE.x, t1=vE.y, ten=1.-smoothstep(t0*.55,t0+.05,u-edge*step(.001,t0)); ten=max(ten,smoothstep(1.-t1-.05,1.-t1*.45,u+edge)); if(pen>1.5) ten=max(ten,(1.-smoothstep(.02,.07,abs(w)))*.6);
  if(role==3) ten=1.; float meat=1.-ten;
  vec3 nn=normalize(vN), across=normalize(vC); nn=normalize(nn-across*(slope*.55*vis+(fine-.5)*.4*v2-sin(strand)*thin*.42*v2+(finer-.5)*.35*v3)*(.35+.65*meat)*(pen>1.5?sign(w):1.));
  float occ=mix(.62,1.,smoothstep(.0,.42,vH))*(1.-groove*.42*vis*(.4+.6*meat))*(1.-(1.-fine)*.16*v2*meat)*(1.-thin*thin*.2*v2*meat)*(1.-(1.-finer)*.14*v3);
  vec3 c=tone[role], s=deep[role], h=high[role]; if(role==1||role==2){ float work=vE.z; c=mix(c,s,.10*(1.-work)); c=mix(c,h,.10*fine*v2); }
  vec3 tc=mix(tone[3],c,role==0?.35:.18), ts=mix(deep[3],s,.4); c=mix(c,tc,ten*.85); s=mix(s,ts,ten*.8);
  color=vec4(lit(nn,c,s,h,occ,mix(.16,.34,ten)),1);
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
