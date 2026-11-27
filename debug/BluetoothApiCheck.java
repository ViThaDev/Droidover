import android.bluetooth.*;
import android.bluetooth.le.*;
import android.os.ParcelUuid;
import java.util.*;
public final class BluetoothApiCheck {
    static void check(boolean ok,String label) { if(!ok) throw new AssertionError(label); }
    public static void main(String[] args) throws Exception {
        byte[] ad={2,1,6,3,3,10,24,5,9,'S','o','n','y',5,(byte)255,45,1,8,9,5,22,10,24,1,2};
        ScanRecord record=ScanRecord.parseFromBytes(ad);
        ParcelUuid uuid=ParcelUuid.fromString("0000180a-0000-1000-8000-00805f9b34fb");
        check(record.getAdvertiseFlags()==6,"Flags");
        check("Sony".equals(record.getDeviceName()),"Device name");
        check(record.getServiceUuids().contains(uuid),"16-bit UUID expansion");
        check(Arrays.equals(record.getManufacturerSpecificData(301),new byte[]{8,9}),"Manufacturer payload");
        check(Arrays.equals(record.getServiceData(uuid),new byte[]{1,2}),"Service data");
        BluetoothDevice device=new BluetoothDevice("02:11:22:33:44:55");
        ScanResult result=new ScanResult(device,record,-40,123);
        check(new ScanFilter.Builder().setServiceUuid(uuid).setManufacturerData(301,new byte[]{8,9}).build().matches(result),"Scan filters");
        check(!new ScanFilter.Builder().setDeviceName("Other").build().matches(result),"Non-matching scan filters");
        check(ScanRecord.parseFromBytes(new byte[]{20,9,1})!=null,"Truncated AD is bounded");
        byte[] uuid128={17,7,(byte)0xba,0x69,(byte)0xe0,(byte)0xf5,0x16,(byte)0xe3,0x2d,(byte)0xb3,(byte)0xad,0x46,0x68,0x50,0x3e,0x20,(byte)0xcc,(byte)0x96};
        check(ScanRecord.parseFromBytes(uuid128).getServiceUuids().get(0).getUuid().toString().equals("96cc203e-5068-46ad-b32d-e316f5e069ba"),"128-bit UUID byte order");
        BluetoothSocket socket=device.createRfcommSocketToServiceRecord(UUID.randomUUID());
        check(socket.getRemoteDevice().equals(device) && !socket.isConnected(),"Socket factory identity");
        try { socket.getInputStream().read(); throw new AssertionError("Read before connect succeeded"); } catch(java.io.IOException expected) { }
        try { socket.connect(); throw new AssertionError("Offline connect succeeded"); } catch(java.io.IOException expected) { }
        socket.close(); socket.close();
        check(socket.getInputStream().read(new byte[0])==0,"Zero-length stream read");
        System.out.println("PASS: advertisement decoding, filters, UUIDs, socket identity and offline failure contracts");
    }
}
