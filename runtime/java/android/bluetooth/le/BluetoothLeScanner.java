package android.bluetooth.le;

import android.bluetooth.BluetoothDevice;
import android.os.Handler;
import android.os.Looper;
import com.macapk.loader.NativeBluetooth;
import java.util.*;

/** CoreBluetooth scan with per-client Android filter and cancellation handling. */
public final class BluetoothLeScanner {
    public static final String EXTRA_CALLBACK_TYPE="android.bluetooth.le.extra.CALLBACK_TYPE";
    public static final String EXTRA_ERROR_CODE="android.bluetooth.le.extra.ERROR_CODE";
    public static final String EXTRA_LIST_SCAN_RESULT="android.bluetooth.le.extra.LIST_SCAN_RESULT";
    private final Map<ScanCallback,Long> clients=new HashMap<>();
    private final Handler handler=new Handler(Looper.getMainLooper());
    public void startScan(ScanCallback callback) { startScan(null,null,callback); }
    public synchronized void startScan(List<ScanFilter> filters,ScanSettings settings,ScanCallback callback) {
        Objects.requireNonNull(callback);
        if(clients.containsKey(callback)) { handler.post(() -> callback.onScanFailed(ScanCallback.SCAN_FAILED_ALREADY_STARTED)); return; }
        if(!NativeBluetooth.available()) { handler.post(() -> callback.onScanFailed(ScanCallback.SCAN_FAILED_INTERNAL_ERROR)); return; }
        List<ScanFilter> predicates=filters==null?Collections.emptyList():new ArrayList<>(filters);
        long id=NativeBluetooth.listen((kind,address,name,bytes,status) -> handler.post(() -> {
            synchronized(this) { if(!clients.containsKey(callback)) return; }
            if(kind==4) { callback.onScanFailed(status); stopScan(callback); return; }
            if(kind!=5) return;
            ScanResult result=new ScanResult(new BluetoothDevice(address),ScanRecord.parseFromBytes(bytes),status,System.nanoTime());
            if(predicates.isEmpty() || predicates.stream().anyMatch(f -> f.matches(result))) callback.onScanResult(1,result);
        }));
        clients.put(callback,id);
        if(!NativeBluetooth.scan(id,true)) { clients.remove(callback); NativeBluetooth.forget(id); handler.post(() -> callback.onScanFailed(ScanCallback.SCAN_FAILED_INTERNAL_ERROR)); }
    }
    public synchronized void stopScan(ScanCallback callback) {
        Long id=clients.remove(callback); if(id!=null) { NativeBluetooth.forget(id); NativeBluetooth.scan(id,false); }
    }
    public int startScan(List<ScanFilter> filters,ScanSettings settings,android.app.PendingIntent intent) {
        return ScanCallback.SCAN_FAILED_FEATURE_UNSUPPORTED;
    }
    public void stopScan(android.app.PendingIntent intent) {}
    public void flushPendingScanResults(ScanCallback callback) {}
}
