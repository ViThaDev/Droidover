import com.macapk.loader.NativeBluetooth;
import android.bluetooth.*;
import java.util.*;
public final class BluetoothHostCheck {
 public static void run(String model) throws Exception {
  if(NativeBluetooth.state()!=12) throw new AssertionError("Host Bluetooth is not powered on");
  String target=null;
  for(String address:NativeBluetooth.devices(0,false)) {
   String name=NativeBluetooth.name(address);
   if(model.equals(name)) target=address;
   System.out.println("Paired device: "+name+" connected="+NativeBluetooth.info(address,3));
  }
  if(target==null) throw new AssertionError("Paired "+model+" not found");
  if(!Arrays.asList(NativeBluetooth.devices(2,true)).contains(target)) throw new AssertionError("Headset missing from A2DP profile");
  String[] services=NativeBluetooth.uuids(target);
  System.out.println("SDP UUIDs: "+Arrays.toString(services));
  if(!Arrays.asList(services).contains("96CC203E-5068-46AD-B32D-E316F5E069BA")) throw new AssertionError("Sony control UUID missing");
  BluetoothDevice device=new BluetoothDevice(target);
  BluetoothSocket socket=device.createRfcommSocketToServiceRecord(UUID.fromString("96cc203e-5068-46ad-b32d-e316f5e069ba"));
  final Throwable[] failure={null};
  Thread thread=new Thread(() -> {
   try { socket.connect(); if(!socket.isConnected()) throw new AssertionError("RFCOMM did not connect");
    System.out.println("RFCOMM connected, MTU="+socket.getMaxTransmitPacketSize());
   } catch(Throwable t) { failure[0]=t; }
  });
  thread.start(); thread.join(30000);
  socket.close();
  if(thread.isAlive()) throw new AssertionError("Connect did not respect timeout");
  if(failure[0]!=null) throw new AssertionError("RFCOMM connection failed",failure[0]);
  if(socket.isConnected()) throw new AssertionError("Socket stayed connected after close");
  System.out.println("PASS: real adapter, paired headset, A2DP, SDP, RFCOMM connection and close");
 }
}
