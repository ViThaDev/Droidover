// Android GATT client backed by CoreBluetooth, with callbacks on its Handler.
package android.bluetooth;

import java.util.Collections;
import java.util.List;
import java.util.UUID;

public final class BluetoothGatt implements BluetoothProfile {

    public static final int GATT_SUCCESS = 0;
    public static final int GATT_READ_NOT_PERMITTED = 0x2;
    public static final int GATT_WRITE_NOT_PERMITTED = 0x3;
    public static final int GATT_INSUFFICIENT_AUTHENTICATION = 0x5;
    public static final int GATT_REQUEST_NOT_SUPPORTED = 0x6;
    public static final int GATT_INSUFFICIENT_ENCRYPTION = 0xf;
    public static final int GATT_INVALID_OFFSET = 0x7;
    public static final int GATT_INVALID_ATTRIBUTE_LENGTH = 0xd;
    public static final int GATT_CONNECTION_CONGESTED = 0x8f;
    public static final int GATT_FAILURE = 0x101;

    public static final int CONNECTION_PRIORITY_BALANCED = 0;
    public static final int CONNECTION_PRIORITY_HIGH = 1;
    public static final int CONNECTION_PRIORITY_LOW_POWER = 2;

    private final BluetoothDevice mDevice;
    private final BluetoothGattCallback mCallback;
    private final android.os.Handler handler;
    private final java.util.List<BluetoothGattService> services = new java.util.ArrayList<>();
    private final java.util.Map<String,Object> attributes = new java.util.HashMap<>();
    private final java.util.Map<Object,String> keys = new java.util.IdentityHashMap<>();
    private final java.util.Set<BluetoothGattCharacteristic> subscriptions = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
    private volatile long token;
    private volatile boolean closed, connected;
    private String pendingKey;
    private int pending;
    private BluetoothGatt(BluetoothDevice device, BluetoothGattCallback callback, android.os.Handler handler) {
        mDevice=device; mCallback=callback;
        this.handler=handler!=null?handler:new android.os.Handler(android.os.Looper.getMainLooper());
    }
    static BluetoothGatt create(BluetoothDevice device, BluetoothGattCallback callback, android.os.Handler handler) {
        BluetoothGatt g=new BluetoothGatt(device,callback,handler);
        g.token=com.macapk.loader.NativeBluetooth.listen((kind,key,detail,value,status) ->
            g.handler.post(() -> g.event(kind,key,detail,value,status)));
        if(!g.connect()) g.handler.post(() -> g.event(10,null,null,null,GATT_FAILURE));
        return g;
    }
    static BluetoothGatt createFailed(BluetoothDevice device, BluetoothGattCallback callback) {
        return create(device,callback,null);
    }
    private static UUID uuid(String value) {
        if(value.length()==4) value="0000"+value+"-0000-1000-8000-00805f9b34fb";
        else if(value.length()==8) value=value+"-0000-1000-8000-00805f9b34fb";
        return UUID.fromString(value);
    }
    private void event(int kind,String key,String detail,byte[] value,int status) {
        if(closed || mCallback==null) return;
        switch(kind) {
        case 10:
            connected=status==STATE_CONNECTED;
            if(!connected) synchronized(this) { pending=0; pendingKey=null; }
            mCallback.onConnectionStateChange(this,status==GATT_FAILURE?GATT_FAILURE:GATT_SUCCESS,
                connected?STATE_CONNECTED:STATE_DISCONNECTED); break;
        case 11: {
            BluetoothGattService service=new BluetoothGattService(uuid(key),status);
            synchronized(this) { services.add(service); attributes.put(key,service); keys.put(service,key); }
            break;
        }
        case 12: {
            String[] path=key.split("/");
            BluetoothGattCharacteristic c=new BluetoothGattCharacteristic(uuid(path[1]),status,0);
            synchronized(this) { ((BluetoothGattService)attributes.get(path[0])).addCharacteristic(c); attributes.put(key,c); keys.put(c,key); }
            break;
        }
        case 13: {
            int slash=key.lastIndexOf('/'); BluetoothGattDescriptor d=new BluetoothGattDescriptor(uuid(key.substring(slash+1)),0);
            synchronized(this) { ((BluetoothGattCharacteristic)attributes.get(key.substring(0,slash))).addDescriptor(d); attributes.put(key,d); keys.put(d,key); }
            break;
        }
        case 14:
            synchronized(this) { pending=0; pendingKey=null; }
            mCallback.onServicesDiscovered(this,status); break;
        case 15: {
            BluetoothGattCharacteristic c;
            boolean read;
            synchronized(this) { c=(BluetoothGattCharacteristic)attributes.get(key); read=pending==2 && java.util.Objects.equals(pendingKey,key); if(read) { pending=0; pendingKey=null; } }
            if(c==null) break;
            if(status==0) c.setValue(value);
            if(read) mCallback.onCharacteristicRead(this,c,value,status);
            else if(status==0 && subscriptions.contains(c)) mCallback.onCharacteristicChanged(this,c,value);
            break;
        }
        case 16: {
            BluetoothGattCharacteristic c;
            synchronized(this) { c=(BluetoothGattCharacteristic)attributes.get(key); pending=0; pendingKey=null; }
            if(c!=null) mCallback.onCharacteristicWrite(this,c,status); break;
        }
        case 17: case 18: case 19: {
            String descriptorKey=kind==19?key+"/2902":key;
            BluetoothGattDescriptor d;
            synchronized(this) { d=(BluetoothGattDescriptor)attributes.get(descriptorKey); pending=0; pendingKey=null; }
            if(d==null) break;
            if(kind==17) { if(status==0) d.setValue(value); mCallback.onDescriptorRead(this,d,status); }
            else mCallback.onDescriptorWrite(this,d,status);
            break;
        }
        case 20:
            synchronized(this) { pending=0; pendingKey=null; }
            mCallback.onReadRemoteRssi(this,Integer.parseInt(detail),status); break;
        }
    }
    public BluetoothDevice getDevice() { return mDevice; }
    public boolean connect() {
        return !closed && com.macapk.loader.NativeBluetooth.available()
            && com.macapk.loader.NativeBluetooth.gattConnect(token,mDevice.getAddress());
    }
    public void disconnect() { if(!closed) com.macapk.loader.NativeBluetooth.gattOperation(token,9,null,null,0); }
    public void close() {
        if(closed) return; closed=true; connected=false;
        com.macapk.loader.NativeBluetooth.forget(token);
        try { com.macapk.loader.NativeBluetooth.gattClose(token); } catch(UnsatisfiedLinkError ignored) { }
    }
    private synchronized boolean operation(int operation,Object attribute,byte[] value,int argument) {
        if(closed || !connected || pending!=0) return false;
        String key=attribute==null?null:keys.get(attribute);
        if(attribute!=null && key==null) return false;
        pending=operation; pendingKey=key;
        if(!com.macapk.loader.NativeBluetooth.gattOperation(token,operation,key,value,argument)) { pending=0; pendingKey=null; return false; }
        return true;
    }
    public synchronized boolean discoverServices() {
        if(!operation(1,null,null,0)) return false;
        services.clear(); attributes.clear(); keys.clear(); return true;
    }
    public synchronized List<BluetoothGattService> getServices() { return new java.util.ArrayList<>(services); }
    public synchronized BluetoothGattService getService(UUID uuid) {
        for(BluetoothGattService s:services) if(s.getUuid().equals(uuid)) return s;
        return null;
    }
    public boolean readCharacteristic(BluetoothGattCharacteristic c) { return c!=null && operation(2,c,null,0); }
    public boolean writeCharacteristic(BluetoothGattCharacteristic c) { return c!=null && operation(3,c,c.getValue(),c.getWriteType()); }
    public int writeCharacteristic(BluetoothGattCharacteristic c,byte[] value,int type) {
        return c!=null && operation(3,c,value,type)?GATT_SUCCESS:GATT_FAILURE;
    }
    public boolean readDescriptor(BluetoothGattDescriptor d) { return d!=null && operation(4,d,null,0); }
    public boolean writeDescriptor(BluetoothGattDescriptor d) { return d!=null && operation(5,d,d.getValue(),0); }
    public int writeDescriptor(BluetoothGattDescriptor d,byte[] value) { return d!=null && operation(5,d,value,0)?GATT_SUCCESS:GATT_FAILURE; }
    public synchronized boolean setCharacteristicNotification(BluetoothGattCharacteristic c,boolean enable) {
        String key=keys.get(c);
        if(closed || !connected || key==null || !com.macapk.loader.NativeBluetooth.gattOperation(token,6,key,null,enable?1:0)) return false;
        if(enable) subscriptions.add(c); else subscriptions.remove(c); return true;
    }
    public boolean readRemoteRssi() { return operation(7,null,null,0); }
    // CoreBluetooth negotiates ATT MTU itself and exposes no Android-style
    // request or reliable-write transaction. Do not report fictitious success.
    public boolean requestMtu(int mtu) { return false; }
    public boolean requestConnectionPriority(int priority) { return false; }
    public boolean beginReliableWrite() { return false; }
    public boolean executeReliableWrite() { return false; }
    public void abortReliableWrite() {}
    @Deprecated public void abortReliableWrite(BluetoothDevice device) { abortReliableWrite(); }
    public void readPhy() {}
    public void setPreferredPhy(int tx,int rx,int options) {}
    @Override public int getConnectionState(BluetoothDevice device) { return mDevice.equals(device)&&connected?STATE_CONNECTED:STATE_DISCONNECTED; }
    @Override public List<BluetoothDevice> getConnectedDevices() { return connected?java.util.Collections.singletonList(mDevice):java.util.Collections.emptyList(); }
    @Override public List<BluetoothDevice> getDevicesMatchingConnectionStates(int[] states) {
        if(states!=null) for(int state:states) if(state==getConnectionState(mDevice)) return java.util.Collections.singletonList(mDevice);
        return java.util.Collections.emptyList();
    }
}
