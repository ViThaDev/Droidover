import android.app.Application;
import android.content.res.*;
import android.view.*;
import android.animation.*;
public final class ViewPropertyAnimatorCheck {
 static void check(boolean value,String text){if(!value)throw new AssertionError(text);}
 static ValueAnimator latest(ViewPropertyAnimator animator)throws Exception{var f=ViewPropertyAnimator.class.getDeclaredField("anim");f.setAccessible(true);return (ValueAnimator)f.get(animator);}
 public static void main(String[] args)throws Exception{
  Application app=new Application();app.macapkInit("fixture",null,null,null,new Resources(null,null,new Configuration()));
  View view=new View(app);var animator=view.animate();check(animator==view.animate(),"View returns one animator");
  int[] ends={0},cancels={0};
  animator.setDuration(1000).setListener(new Animator.AnimatorListenerAdapter(){public void onAnimationCancel(Animator a){cancels[0]++;}});
  animator.translationY(200).withEndAction(()->ends[0]++).start();
  ValueAnimator first=latest(animator);first.setCurrentPlayTime(500);
  float middle=view.getTranslationY();check(middle>0&&middle<200,"Intermediate animation position");
  view.animate().cancel();check(view.getTranslationY()==middle,"Cancel does not jump to endpoint");check(ends[0]==0&&cancels[0]==1,"Cancel skips end action, delivers cancellation");
  view.setTranslationY(0);animator.translationY(80).start();ValueAnimator move=latest(animator);
  animator.alpha(.25f).start();ValueAnimator fade=latest(animator);
  move.end();fade.end();check(view.getTranslationY()==80&&view.getAlpha()==.25f,"Disjoint animations coexist");
  animator.translationY(20).translationY(40).start();latest(animator).end();check(view.getTranslationY()==40,"Last queued target wins");
  animator.alpha(1).start();latest(animator).end();check(view.getTranslationY()==40,"Previous properties are not replayed");
  animator.translationY(90);animator.cancel();animator.start();check(view.getTranslationY()==40,"Cancel removes pending automatic start");
  check(ends[0]==0,"One-shot end action does not leak to reused animator");
  System.out.println("PASS: animator identity, cancellation, snapshots, reuse, disjoint properties and pending-start cancellation");
  System.exit(0);
 }
}
