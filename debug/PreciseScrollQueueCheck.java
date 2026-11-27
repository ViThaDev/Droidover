package com.macapk.loader;
public final class PreciseScrollQueueCheck {
 public static void main(String[] args) {
  PreciseScrollQueue q=new PreciseScrollQueue();int scheduled=0;
  double sumX=0,sumY=0;
  for(int i=0;i<10000;i++) { double dx=i%2==0?.125:-.0625,dy=.03125;sumX+=dx;sumY+=dy;if(q.add(1,2,3,4,dx,dy,i+1))scheduled++; }
  if(scheduled!=1)throw new AssertionError("unbounded event queue");
  var batch=q.take();if(batch.dx()!=sumX||batch.dy()!=sumY||batch.oldestNanos()!=1)throw new AssertionError("lost movement or delivery timestamp");
  if(!q.add(5,6,7,8,-.25,-.5,12000))throw new AssertionError("next delivery not scheduled");
  batch=q.take();if(batch.dx()!=-.25||batch.dy()!=-.5||batch.x()!=5||batch.width()!=7)throw new AssertionError("reversal or position lost");
  System.out.println("PASS: 10000 precise events use one pending delivery, preserve fractional distance, reversal and timestamp");
 }
}
