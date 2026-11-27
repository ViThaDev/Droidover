import android.app.Application;
import android.content.res.*;
import android.view.*;
import android.widget.*;
import com.macapk.loader.ResourceIndex;

/** The unchanged app requests transparent dividers; they must still occupy space. */
public final class SonyLayoutSpacingCheck {
    public static void main(String[] args) throws Exception {
        Configuration cfg=Configuration.macapkPhoneDefaults();
        ResourceIndex index=new ResourceIndex(cfg,args[0]);
        Resources.macapkSetResourceIndex(index);
        Application app=new Application();
        app.macapkInit("com.sony.songpal.mdr",null,null,null,new Resources(null,null,cfg));
        int layout=index.idOfName("fragment_shortcut","layout","com.sony.songpal.mdr");
        XmlResourceParser xml=app.getResources().getLayout(layout);
        LinearLayout list=null;
        while(xml.next()!=org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
            if(xml.getEventType()!=org.xmlpull.v1.XmlPullParser.START_TAG) continue;
            String id=xml.getAttributeValue("http://schemas.android.com/apk/res/android","id");
            if(id!=null && id.contains("shortcut_container")) {
                list=new LinearLayout(app,android.util.Xml.asAttributeSet(xml)); break;
            }
        }
        xml.close();
        if(list==null) throw new AssertionError("Shortcut container not found");
        if(list.getShowDividers()!=LinearLayout.SHOW_DIVIDER_MIDDLE)
            throw new AssertionError("XML middle dividers not applied: "+list.getShowDividers());
        int gap=list.getDividerDrawable().getIntrinsicHeight();
        if(gap<=0) throw new AssertionError("Transparent divider has no height");
        list.setOrientation(LinearLayout.VERTICAL);
        for(int i=0;i<3;i++) list.addView(new View(app),new LinearLayout.LayoutParams(100,60));
        for(int count:new int[]{3,2,3}) {
            list.getChildAt(1).setVisibility(count==2?View.GONE:View.VISIBLE);
            list.measure(View.MeasureSpec.makeMeasureSpec(100,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(1000,View.MeasureSpec.AT_MOST));
            list.layout(0,0,100,list.getMeasuredHeight());
            if(list.getMeasuredHeight()!=count*60+(count-1)*gap) throw new AssertionError("Incorrect divider measurement");
            int bottom=-gap;
            for(int i=0;i<3;i++) {View row=list.getChildAt(i);if(row.getVisibility()==View.GONE)continue;
                if(row.getTop()!=bottom+gap)throw new AssertionError("Missing gap before row "+i);
                bottom=row.getBottom();
            }
        }
        System.out.println("PASS: Sony shortcut XML supplies "+gap+"px gaps, including after visibility changes");
        System.exit(0);
    }
}
