import android.app.*;import android.content.res.*;import com.macapk.loader.*;
public class RecyclerLayoutCheck {
 public static void main(String[] args)throws Exception {
  for(String name:new String[]{"sRealW","sRealH"}) {var f=DisplayConfig.class.getDeclaredField(name);f.setAccessible(true);f.setInt(null,name.equals("sRealW")?448:916);}
  var cfg=Configuration.macapkPhoneDefaults();var index=new ResourceIndex(cfg,args[0]);Resources.macapkSetResourceIndex(index);index.setApplicationThemeName("AppTheme.FollowSystem");
  var app=new Application();app.macapkInit("com.sony.songpal.mdr",null,null,null,new Resources(null,null,cfg));app.setTheme(index.idOfName("AppTheme.FollowSystem","style","com.sony.songpal.mdr"));
  var loader=new AppClassLoader(new java.net.URL[]{java.nio.file.Path.of(args[1]).toUri().toURL(),java.nio.file.Path.of(args[2]).toUri().toURL()},RecyclerLayoutCheck.class.getClassLoader(),"com.sony.songpal.mdr",new java.io.File("test-runs/checks"),new java.io.File("test-runs/checks"),args[0]);
  Class.forName("RecyclerLayoutFixture",true,loader).getMethod("run",Application.class).invoke(null,app);
  System.out.println("PASS: real bundled RecyclerView insertion, removal and repeated row layout");
  System.exit(0);
 }
}
