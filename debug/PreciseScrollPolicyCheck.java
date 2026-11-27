package com.macapk.loader;
public final class PreciseScrollPolicyCheck {
 static void check(boolean condition){if(!condition)throw new AssertionError("gesture policy");}
 public static void main(String[] args){
  PreciseScrollPolicy p=new PreciseScrollPolicy();
  check(!p.generic(1,false,0,true)); // zero-delta contact start
  check(p.generic(4,false,-1,true));check(p.generic(8,false,0,true));check(p.generic(1,true,-1,true));
  check(!p.generic(1,false,2,true));check(!p.generic(4,false,10,true));check(!p.generic(8,false,0,true));check(p.suppressMomentum(true));
  check(p.generic(1,false,2,false));check(p.generic(4,false,10,true)); // reaching top mid-gesture must not become a refresh
  check(p.generic(8,false,0,true));check(p.generic(1,true,2,true));
  check(p.generic(1,false,-2,true));check(p.generic(4,false,3,true)); // reversal keeps original interpretation
  System.out.println("PASS: deliberate top pull preserved; mid-gesture top/reversal and momentum cannot start refresh");
 }
}
