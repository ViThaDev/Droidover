import android.app.Application;
import android.view.*;
import android.widget.TextView;
import androidx.recyclerview.widget.*;
public class RecyclerLayoutFixture {
 public static void run(Application app) {
  RecyclerView rv=new RecyclerView(app);
  rv.setLayoutManager(new LinearLayoutManager(app));
  rv.setItemAnimator(null);
  class Holder extends RecyclerView.c0 { Holder(View v){super(v);} }
  class Adapter extends RecyclerView.Adapter<Holder> {
   int count=12;
   public int getItemCount(){return count;}
   public Holder onCreateViewHolder(ViewGroup parent,int type) {
    TextView v=new TextView(app);v.setLayoutParams(new RecyclerView.p(-1,70));return new Holder(v);
   }
   public void onBindViewHolder(Holder h,int p){((TextView)h.itemView).setText("Row "+p);}
  }
  Adapter adapter=new Adapter();rv.setAdapter(adapter);
  for(int pass=0;pass<5;pass++) {
   if(pass==1){adapter.count=4;adapter.notifyItemRangeRemoved(4,8);}
   if(pass==2){adapter.count=12;adapter.notifyItemRangeInserted(4,8);}
   rv.measure(View.MeasureSpec.makeMeasureSpec(448,1073741824),View.MeasureSpec.makeMeasureSpec(916,1073741824));
   rv.layout(0,0,448,916);
   System.out.println("pass="+pass+" children="+rv.getChildCount());
   int bottom=0;
   for(int i=0;i<rv.getChildCount();i++){View v=rv.getChildAt(i);System.out.println(" child="+i+" top="+v.getTop()+" bottom="+v.getBottom()+" measured="+v.getMeasuredHeight());if(v.getTop()<bottom)throw new AssertionError("overlap");bottom=v.getBottom();}
  }
 }
}
