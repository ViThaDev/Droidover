package com.macapk.loader;
/** Latch one input interpretation per contact; momentum never starts a pull. */
final class PreciseScrollPolicy {
 private int mode;private boolean refresh;
 boolean generic(int phase,boolean momentum,float dy,boolean top) {
  if(momentum)return !refresh;
  if((phase&1)!=0){mode=0;refresh=false;}
  if(mode==0 && dy!=0){refresh=dy>0 && top;mode=refresh?2:1;}
  boolean generic=mode==1;
  if((phase&(8|16))!=0)mode=0;
  return generic;
 }
 boolean suppressMomentum(boolean momentum){return momentum && refresh;}
 boolean pending(){return mode==0;}
}
