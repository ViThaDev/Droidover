package com.macapk.loader;
/** One pending delivery; preserves summed movement and bounds queue growth. */
final class PreciseScrollQueue {
 record Batch(float x,float y,float width,float height,double dx,double dy,long oldestNanos) {}
 private double dx,dy; private float x,y,w,h;private long oldest; private boolean pending;
 synchronized boolean add(float x,float y,float w,float h,double dx,double dy,long now) {
  this.x=x;this.y=y;this.w=w;this.h=h;this.dx+=dx;this.dy+=dy;
  if(pending)return false;pending=true;oldest=now;return true;
 }
 synchronized Batch take(){Batch b=new Batch(x,y,w,h,dx,dy,oldest);dx=dy=0;pending=false;return b;}
}
