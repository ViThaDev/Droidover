package com.macapk.loader;
/** Bounded, opt-in numeric telemetry. No view text, pixels, coordinates or account data. */
public final class AuthenticatorUiDiagnostics {
 private static final String MODE=System.getenv("MACAPK_AUTH_UI_DIAGNOSTICS");
 private static final long START=System.nanoTime(), END=START+60_000_000_000L;
 private static final boolean ON=java.util.Set.of("baseline","no-shadow","draw-only").contains(MODE==null?"":MODE);
 static { if(ON) com.macapk.gms.ProtectedAccounts.reportUiMetric("session",0,MODE.equals("baseline")?1:MODE.equals("no-shadow")?2:3); }
 private static long next=START+5_000_000_000L,maxFrame,maxDelivery;private static int frames,jank,gestures,momentum,phases,layouts,pullProbes,pullTop;
 public static boolean active(){return ON && System.nanoTime()<END;}
 public static boolean mode(String value){return active() && value.equals(MODE);}
 public static synchronized void gesture(int phase,boolean coast){if(!active())return;gestures++;if(coast)momentum++;phases|=phase;}
 public static synchronized void refresh(boolean top){if(active()){pullProbes++;if(top)pullTop++;}}
 public static synchronized void delivery(long delay){if(active())maxDelivery=Math.max(maxDelivery,delay);}
 public static synchronized void frame(long duration,boolean layout){
  if(!active())return;frames++;if(layout)layouts++;if(duration>33_000_000L)jank++;maxFrame=Math.max(maxFrame,duration);
  long now=System.nanoTime();if(now<next)return;next=now+5_000_000_000L;
  final int f=frames,j=jank,g=gestures,m=momentum,p=phases,l=layouts,pr=pullProbes,pt=pullTop;
  final int fm=(int)Math.min(100000,maxFrame/1_000_000),dm=(int)Math.min(100000,maxDelivery/1_000_000);
  frames=jank=gestures=momentum=phases=layouts=pullProbes=pullTop=0;maxFrame=maxDelivery=0;
  // Broker work never runs on the event/render thread; at most twelve batches.
  Thread worker=new Thread(()->{
   com.macapk.gms.ProtectedAccounts.reportUiMetric("frames",f,fm);
   com.macapk.gms.ProtectedAccounts.reportUiMetric("layouts",l,j);
   com.macapk.gms.ProtectedAccounts.reportUiMetric("gestures",g,p);
   com.macapk.gms.ProtectedAccounts.reportUiMetric("momentum",m,dm);
   com.macapk.gms.ProtectedAccounts.reportUiMetric("refresh",pr,pt);
  },"Mac.apk-ui-metrics");worker.setDaemon(true);worker.start();
 }
 private AuthenticatorUiDiagnostics(){}
}
