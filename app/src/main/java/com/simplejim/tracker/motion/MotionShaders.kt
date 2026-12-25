package com.simplejim.tracker.motion

// The OpenGL ES 3.0 programs of the 3D figures. Copied from the web version by tools/shaders.js, so both look the same.

private const val LIGHT = """uniform vec3 tone[12]; uniform vec3 deep[12]; uniform vec3 high[12]; uniform float dark; out vec4 color;
float hash(vec2 p){ p=fract(p*vec2(123.34,456.21)); p+=dot(p,p+45.32); return fract(p.x*p.y); }
float noise(vec2 p){ vec2 i=floor(p), f=fract(p); f=f*f*(3.-2.*f); return mix(mix(hash(i),hash(i+vec2(1,0)),f.x),mix(hash(i+vec2(0,1)),hash(i+vec2(1,1)),f.x),f.y); }
// One soft lamp from the upper left, one weak one from the right, light from the sky and a little thrown back from the ground, so shade keeps its shape and colour.
vec3 lit(vec3 n, vec3 c, vec3 shade, vec3 shine, float occ, float gloss){
  n=normalize(vec3(n.xy,max(n.z,.03))); vec3 k=normalize(vec3(-.45,.62,.66)), f=normalize(vec3(.75,.1,.5)); float d=dot(n,k)*.5+.5; d*=d; float s=max(dot(n,f),0.)*.22+(n.y*.5+.5)*.16+max(.8*n.z-.6*n.y,0.)*.15;
  float l=clamp(d*.92+s,0.,1.25)*occ; vec3 hv=normalize(k+vec3(0,0,1)); float q=max(dot(n,hv),0.), e=1.-n.z; q*=q; float q4=q*q, q8=q4*q4, sp=q8*q8*q8*q*gloss*occ, rim=e*e*e*.22*(n.y*.5+.6);
  vec3 r=mix(shade,c,smoothstep(.1,.95,l)); r=mix(r,shine,smoothstep(.85,1.2,l)*.6+sp); return mix(r,shine,rim*occ); }
"""

/** Rounds the 5 by 5 net of each muscle into a smooth belly. */
internal const val MUSCLE_POINTS = """#version 300 es
precision highp float; precision highp int;
layout(location=0) in vec2 g; uniform highp sampler2D net; uniform mat4 view; uniform mat3 turn;
out vec3 vN; out vec3 vA; out vec3 vC; out vec3 vUV; out vec3 vW; flat out vec4 vK; flat out vec4 vE; out float vH; flat out float vS;
vec4 basis(float t){ float a=t*t, b=a*t; return .5*vec4(-t+2.*a-b, 2.-5.*a+3.*b, t+4.*a-3.*b, b-a); }
vec4 slope(float t){ float a=t*t; return .5*vec4(-1.+4.*t-3.*a, -10.*t+9.*a, 1.+8.*t-9.*a, 3.*a-2.*t); }
vec3 at(int r,int i,int j){ return texelFetch(net, ivec2(clamp(i,0,4)*5+clamp(j,0,4), r),0).xyz; }
void main(){
  int r=gl_InstanceID; vK=texelFetch(net,ivec2(25,r),0); vE=texelFetch(net,ivec2(26,r),0); vS=texelFetch(net,ivec2(0,r),0).w;
  float U=g.x*4., V=g.y*4.; int i=min(3,int(U)), j=min(3,int(V)); float a=U-float(i), b=V-float(j);
  vec4 bu=basis(a), bv=basis(b), du=slope(a), dv=slope(b); vec3 p=vec3(0), Su=vec3(0), Sv=vec3(0);
  for(int m=0;m<4;m++){ vec3 c=vec3(0), d=vec3(0); for(int n=0;n<4;n++){ vec3 q=at(r,i+m-1,j+n-1); c+=q*bv[n]; d+=q*dv[n]; } p+=c*bu[m]; Su+=c*du[m]; Sv+=d*bu[m]; }
  Su*=4.; Sv*=4.;
  // Belly: fullest between the tendons, rounded across.
  float box=step(900.,vE.w), w=g.y*2.-1., x=g.x;
  float su=mix(.72,.35,box), bell=pow(max(sin(3.14159265*x),0.),su), across=pow(max(1.-w*w,0.),mix(.5,.4,box));
  float e=.012, bell2=pow(max(sin(3.14159265*min(x+e,1.)),0.),su), bell1=pow(max(sin(3.14159265*max(x-e,0.)),0.),su);
  float ac2=pow(max(1.-(w+.04)*(w+.04),0.),mix(.5,.4,box)), ac1=pow(max(1.-(w-.04)*(w-.04),0.),mix(.5,.4,box));
  float h=vK.z*bell*across-.0015-.0025*step(.99,x); float hu=vK.z*(bell2-bell1)/(2.*e)*across, hv=vK.z*bell*(ac2-ac1)/.04;
  vec3 N=normalize(cross(Su,Sv)+vec3(1e-9)); N*=sign(vK.y);
  float lu=max(dot(Su,Su),1e-6), lv=max(dot(Sv,Sv),1e-6);
  vec3 G=Su/lu*hu+Sv/lv*hv; float gl=length(G); if(gl>1.6) G*=1.6/gl;
  vN=turn*normalize(N-G); vA=turn*(Su/sqrt(lu)); vC=turn*(Sv/sqrt(lv)); vH=bell*across;
  // Weighed by the local width, so that fibres stay straight where a strip widens instead of zigzagging from triangle to triangle.
  float q=sqrt(lv)+.004; vUV=vec3(x,w*q,q);
  // How many metres of the picture, square to the fibres, one whole width of the strip takes: straight fibres, slanted ones, and those on the other side of a feather.
  // Worked out here and not from pixel to pixel, or the fibres would run together in one triangle and part again in the next.
  vec2 A=(turn*(Su+N*clamp(hu,-1.6*sqrt(lu),1.6*sqrt(lu)))).xy, B=(turn*(Sv+N*clamp(hv,-1.6*sqrt(lv),1.6*sqrt(lv)))).xy; float sl=vK.w>1.5?-1.1:.42*vK.w;
  vW=(A.x*B.y-A.y*B.x)/(vec3(length(A),length(A-sl*B),length(A+sl*B))+1e-6);
  gl_Position=view*vec4(p+N*h,1);
}"""

/** Draws the fibres and tendons. */
internal const val MUSCLE_COLORS = """#version 300 es
precision highp float; precision highp int;
${LIGHT}uniform float pixel; in vec3 vN; in vec3 vA; in vec3 vC; in vec3 vUV; in vec3 vW; flat in vec4 vK; flat in vec4 vE; in float vH; flat in float vS;
// Two calm noises for the price of one, and one that runs along a single line.
vec2 pick(vec2 p){ vec3 q=fract(p.xyx*vec3(.1031,.1130,.0973)); q+=dot(q,q.yzx+33.33); return fract((q.xx+q.yz)*q.zy); }
vec2 two(vec2 p){ vec2 i=floor(p), f=fract(p); f=f*f*(3.-2.*f); return mix(mix(pick(i),pick(i+vec2(1,0)),f.x),mix(pick(i+vec2(0,1)),pick(i+vec2(1,1)),f.x),f.y); }
float run(float a, float u){ float i=floor(u), f=u-i; return mix(hash(vec2(a,i)),hash(vec2(a,i+1.)),f*f*(3.-2.*f)); }
// How much of a line can still be shown without breaking up into dots; w is the width of a pixel, counted in lines.
float seen(float w){ return 1.-smoothstep(.2,.48,w); }
// Round cords lying side by side: x their height (0 in the furrow, 1 on top), y how steeply they rise across. w is the width of a pixel:
// the furrow is never narrower than that, so it stays a line and does not break up into dots.
vec2 cord(float f, float w){ float a=fract(f)-.5, d=.5-abs(a), e=min(.03+.75*w,.4), r=sqrt(d*d+e*e), b=max(.5-r,0.), h=sqrt(1.-3.7*b*b), low=sqrt(1.-3.7*(.5-e)*(.5-e)); return vec2(clamp((h-low)/(1.-low),0.,1.),-sign(a)*3.7*b/h*.5*d/r); }
void main(){
  int role=int(vK.x+.5); float u=vUV.x, w=vUV.y/vUV.z, seed=mod(vE.w,1000.), n=abs(vK.y)*1.05, pen=vK.w, plain=vE.w>900.?.3:1.;
  // Feathered muscles send their fibres out from a middle tendon.
  float x=w, half_=1., slant=.42*pen; if(pen>1.5){ x=abs(w); half_=sign(w); slant=-1.1; } float f=(x*.5+.5+u*slant)*n;
  // The width of a pixel, counted in fibres; pixel is its width in metres.
  float fw=n*pixel/max(abs(half_<0.?vW.z:vW.y),1e-5)+1e-4;
  // Bundles of uneven width that drift together and apart along their length.
  // Every noise fades to its middle before its cells get finer than two pixels, or it would sparkle.
  vec2 far=two(vec2(f*.3+seed,u*2.)), near=vec2(.5); float s1=seen(fw*.5); if(s1>0.) near=mix(near,two(vec2(f*.95+seed*2.,u*2.8)),s1); float own=near.x; f+=((far.x-.5)*1.1+(own-.5)*.28)*plain;
  // Three sizes of fibre: bundles, the strands inside each bundle and hair-fine lines. Strands and hairs fade out before they get thinner than a pixel can show.
  // Bundles run together two by two instead, and again, so that their furrows are never less than two or three pixels apart: coming nearer only adds new lines
  // between those that are there and moves none, and a muscle that narrows to its tendon keeps clear lines. z is how many are one, a how far every second line is gone.
  vec2 in_=vec2(.5); float t=.5, s2=seen(fw*1.05), s3=seen(fw*2.6); if(s2>0.) in_=mix(in_,two(vec2(f*2.1+seed,u*4.)),s2); if(s3>0.) t=mix(t,noise(vec2(f*5.3+seed,u*11.)),s3); float f2=f*3.+near.y*.9, f3=f*9.+t*.6;
  float g=max(log2(fw*3.),0.), z=exp2(-floor(g)), a=smoothstep(0.,.75,fract(g)), v1=exp2(-.55*g), v2=seen(fw*3.1), v3=seen(fw*9.3);
  // What does not show is not worked out: most pixels of a small picture need one cord only.
  vec2 big=cord(f*z,fw*z), mid=vec2(0), hair=vec2(0); if(a>0.) big=mix(big,cord(f*z*.5,fw*z*.5),a); if(v2>0.) mid=cord(f2,fw*3.3); if(v3>0.) hair=cord(f3,fw*9.9);
  // Furrows open and close along their length: where one closes, two bundles run together. A shortening muscle has deeper ones, a stretched one is smoother.
  float tight=clamp((1.-vS)*2.6,-.3,1.), calm=role==0?.85:1., open=run(floor(f*z+.5)/z*1.7+seed,u*2.6); if(a>0.) open=mix(open,run(floor(f*z*.5+.5)/z*3.4+seed,u*2.6),a);
  float depth=mix(.45,1.3,smoothstep(.05,.8,open))*(1.+.25*tight)*(.8+.4*far.y)*calm, fine=mix(.7,1.6,in_.x)*(1.35-.5*far.y)*(1.+.2*tight);
  float gap=1.-big.x, slit=1.-mid.x, furrow=mix(.1,gap*mix(gap,sqrt(gap),.55),v1)*depth, thin=mix(.15,slit*sqrt(slit),v2)*fine, hairs=mix(.22,1.-hair.x,v3);
  // Pale tendon at both ends: the red ends in uneven fingers, and silvery threads run in between them.
  float t0=vE.x, t1=vE.y, tip=.5+(near.y-.5)*1.1+(far.x-.5)*.5+(in_.y-.5)*.4+(t-.5)*.25+(.65-big.x)*.55*v1+(.55-mid.x)*.3*v2, ten=max((1.-smoothstep(t0*.2,t0+.12,u))*step(.001,t0),smoothstep(1.-t1-.09,1.-t1*.4,u)*step(.001,t1));
  ten=smoothstep(tip-.26,tip+.3,ten*1.5-.3)*min(1.,ten*5.); if(pen>1.5) { float pw=2.*pixel/max(abs(vW.x),1e-5); ten=max(ten,(1.-smoothstep(.02+pw*.4,.07+pw*1.4,x))*.6/(1.+pw*7.)); }
  if(role==3) ten=1.; float meat=1.-ten, k=mix(.3,1.,meat);
  // Silver threads of the tendon.
  float thread=mix(.45,mid.x*(.4+.6*hair.x*v3+.6*(1.-v3)),v2)*(.5+t);
  vec3 across=normalize(vC)*half_, along=normalize(vA);
  vec3 nn=normalize(normalize(vN)-across*k*(big.y*.72*depth*v1+mid.y*.5*fine*v2+hair.y*.24*v3));
  float occ=mix(.5,1.,smoothstep(.0,.42,vH))*(.93+.12*vH)*(1.-min(furrow*.66,.82)*k)*(1.-min(thin*.5,.75)*k)*(1.-hairs*.28*k);
  vec3 c=tone[role], s=deep[role], h=high[role];
  if(role!=3){
    // Every bundle has a tone of its own, which changes along it; the working muscles are richer in the furrows and fill with colour as they work.
    float on=role==0?.55:1.; c=mix(c,s,on*(.2*own+.06*(1.-vE.z))); c=mix(c,h,on*((.52-.3*own)*mix(.5,big.x*big.x,v1)*mix(.75,mid.x,v2)+.06*tight+.12*max(tight,0.)*vH*vE.z));
    c=mix(c,s,on*clamp(furrow*.7+thin*.46+hairs*.16,0.,.8));
  }
  s*=1.-min(furrow*.3+thin*.16,.4)*k*(role==0?.6:1.);
  vec3 tc=mix(tone[3],tone[role],role==0?.35:.3), ts=mix(deep[3],s,.4); tc=mix(tc,high[3],.3*thread); tc=mix(tc,ts,.22*(1.-thread)); c=mix(c,tc,ten*.88); s=mix(s,ts,ten*.8); h=mix(h,high[3],ten*.5);
  // Wet sheen: a narrow band of light that runs across the fibres, broken up by them.
  vec3 to=normalize(vec3(-.45,.62,.66)+vec3(0,0,1)); float ta=dot(normalize(along+nn*.12*(own-.5)),to), sh=max(1.-ta*ta,0.), s4=sh*sh*sh*sh, s8=s4*s4, sheen=s8*s8*sh*sh*max(dot(nn,to),0.);
  vec3 r=lit(nn,c,s,h,occ,mix(.10,.3,ten)); r=mix(r,h,clamp(sheen*sheen*.28*(.35+.65*big.x)*(.6+.4*mid.x*v2)*occ,0.,1.)); color=vec4(r,1);
}"""

/** Everything that is not a muscle. */
internal const val SOLID_POINTS = """#version 300 es
precision highp float; precision highp int;
layout(location=0) in vec3 p; layout(location=1) in vec3 n; layout(location=2) in float c; uniform mat4 view; uniform mat3 turn; uniform float pixel; out vec3 vN; out vec2 vP; flat out int vC;
// pixel: its width in metres. Tendons on hands and feet (THIN) sink 6 mm away from the eye, under the skin, where they would break up into dots.
void main(){ vN=turn*n; vC=int(c+.5); gl_Position=view*vec4(p,1); gl_Position.z+=step(.2,fract(c))*.0012*smoothstep(.0012,.0024,pixel); vP=gl_Position.xy; }"""

/** Plain surfaces. */
internal const val SOLID_COLORS = """#version 300 es
precision highp float; precision highp int;
${LIGHT}in vec3 vN; in vec2 vP; flat in int vC; void main(){
  bool steel=vC==6, body=vC<5; vec3 n=normalize(normalize(vN)+vec3(clamp(vP,-1.,1.)*.1,0)); n.z=max(n.z,.0); vec3 m=vec3(2.*n.z*n.xy,2.*n.z*n.z-1.); float b=dot(m,vec3(-.51,.66,.55));
  vec3 r=lit(n,tone[vC],deep[vC],high[vC],vC==4?.84:1.,steel?.3:.08);
  if(steel){ r=mix(r,deep[6],.5*(1.-smoothstep(.0,.3,abs(m.y+.18)))); r=mix(r,high[6],.75*smoothstep(.62,.86,b)); }
  else r=mix(r,high[vC],vC==10?.35*smoothstep(.55,.9,b):body?.07*smoothstep(.3,1.,b):.2*smoothstep(-.1,1.,b));
  color=vec4(r,1); }"""

/** The ground. */
internal const val FLOOR_POINTS = """#version 300 es
precision highp float; precision highp int;
layout(location=0) in vec3 p; uniform mat4 view; uniform mat4 lay; out vec2 q; out vec3 w; void main(){ q=p.xy; vec4 k=lay*vec4(p.x,0,p.y,1); w=k.xyz; gl_Position=view*vec4(mat3(1)*w,1); }"""

/** Soft shadows where the feet and plates stand. */
internal const val FLOOR_COLORS = """#version 300 es
precision highp float; precision highp int;
in vec2 q; uniform vec4 line[28]; uniform vec2 soft[28]; uniform vec2 size; uniform vec2 mid; uniform vec3 ground; uniform vec3 shadow; out vec4 color;
void main(){ float r=length(q); float a=1.-smoothstep(.86,1.,r); vec2 p=mid+q*size; float s=1.;
  for(int i=0;i<28;i++){ vec2 k=soft[i]; if(k.y<=0.) break; vec2 e=line[i].xy, b=line[i].zw-e, d=p-e; d=(d-b*clamp(dot(d,b)/(dot(b,b)+1e-6),0.,1.))/k.x; s*=1.-k.y*exp(-dot(d,d)); }
  color=vec4(mix(ground,shadow,(1.-s)*.8),a); }"""
