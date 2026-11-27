import android.app.Activity;
import android.content.Intent;
import android.bluetooth.BluetoothAdapter;
import android.os.Handler;

/** A missing host Bluetooth bridge must return cancellation rather than throw. */
public class BluetoothEnableRequestCheck {
 static class Caller extends Activity {
  int code=-1,result=999;
  @Override public void onActivityResult(int request,int value,Intent data) {code=request;result=value;}
 }
 public static void main(String[] args) {
  Caller caller=new Caller();
  caller.startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE),37);
  Handler.drainGlobal();
  if(caller.code!=37 || caller.result!=Activity.RESULT_CANCELED)
   throw new AssertionError("Expected cancelled host request, got "+caller.code+"/"+caller.result);
  System.out.println("PASS: unavailable Bluetooth request returns cancellation");System.exit(0);
 }
}
