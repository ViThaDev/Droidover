import android.app.Application;
import android.content.res.*;
import android.view.View;
import com.macapk.loader.ResourceIndex;

public final class FragmentTagIsolationCheck {
    public static void main(String[] args) throws Exception {
        Configuration cfg=Configuration.macapkPhoneDefaults();
        ResourceIndex index=new ResourceIndex(cfg,args[0]); Resources.macapkSetResourceIndex(index);
        Application app=new Application(); app.macapkInit("com.sony.songpal.mdr",null,null,null,new Resources(null,null,cfg));
        int key=index.idOfName("fragment_container_view_tag","id","com.sony.songpal.mdr");
        if(key==0) throw new AssertionError("Real fragment tag id is missing");
        // A class name recognized by the production LifecycleOwner probe.
        Object fragment=new androidx.lifecycle.LifecycleOwner() {};
        View root=new View(app), sibling=new View(app);
        root.setTag(key,fragment);
        if(root.getTag(key)!=fragment || sibling.getTag(key)!=null)
            throw new AssertionError("A sibling acquired another Fragment's per-view tag");
        int ownerKey=index.idOfName("view_tree_lifecycle_owner","id","com.sony.songpal.mdr");
        if(ownerKey==0) throw new AssertionError("Real lifecycle owner id is missing");
        root.setTag(ownerKey,fragment);
        if(sibling.getTag(ownerKey)!=fragment) throw new AssertionError("Detached lifecycle-owner lookup regressed");
        System.out.println("PASS: fragment root tags stay local; detached lifecycle owners still resolve");
    }
}
