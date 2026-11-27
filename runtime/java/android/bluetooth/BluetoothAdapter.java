// Android adapter and profile queries backed by the macOS host bridge.
package android.bluetooth;

public class BluetoothAdapter {
    private static final BluetoothAdapter HOST = new BluetoothAdapter();
    private final android.os.Handler callbacks = new android.os.Handler(android.os.Looper.getMainLooper());
    private volatile long discovery;
    private final java.util.Map<LeScanCallback, android.bluetooth.le.ScanCallback> legacyScans = new java.util.concurrent.ConcurrentHashMap<>();
    static java.util.List<BluetoothDevice> hostDevices(int profile, boolean connected) {
        java.util.List<BluetoothDevice> out = new java.util.ArrayList<>();
        try { for (String address : com.macapk.loader.NativeBluetooth.devices(profile, connected)) out.add(new BluetoothDevice(address)); }
        catch (UnsatisfiedLinkError ignored) { }
        return out;
    }
    static int hostConnection(BluetoothDevice device, int profile) {
        return device != null && hostDevices(profile, true).contains(device) ? BluetoothProfile.STATE_CONNECTED : BluetoothProfile.STATE_DISCONNECTED;
    }
    static java.util.List<BluetoothDevice> matching(int profile, int[] states) {
        java.util.List<BluetoothDevice> out = new java.util.ArrayList<>();
        if (states != null) for (BluetoothDevice d : hostDevices(profile, false)) {
            int state = hostConnection(d, profile);
            for (int wanted : states) if (wanted == state) { out.add(d); break; }
        }
        return out;
    }
    public BluetoothAdapter() {}

    /** No Bluetooth adapter is exposed to guest apps. AOSP returns null
     *  here on devices/contexts without Bluetooth; we always do. */
    public static BluetoothAdapter getDefaultAdapter() { return com.macapk.loader.NativeBluetooth.available() ? HOST : null; }

    public boolean isEnabled()       { return getState() == STATE_ON; }
    public int     getState()        { return com.macapk.loader.NativeBluetooth.state() == STATE_ON ? STATE_ON : STATE_OFF; }
    public String  getAddress()      { return "02:00:00:00:00:00"; } // AOSP's redacted constant
    public String  getName()         { return null; }
    public boolean enable()          { return false; }
    public boolean disable()         { return false; }
    public boolean isDiscovering()   { return discovery != 0; }
    public boolean cancelDiscovery() {
        long id = discovery; if (id == 0) return false;
        boolean stopped = com.macapk.loader.NativeBluetooth.discover(id, false);
        discovery = 0; com.macapk.loader.NativeBluetooth.forget(id);
        com.macapk.loader.NativeBluetooth.broadcast(new android.content.Intent(ACTION_DISCOVERY_FINISHED));
        return stopped;
    }
    public boolean setName(String name) { return false; }

    public static final int STATE_OFF         = 10;
    public static final int STATE_TURNING_ON  = 11;
    public static final int STATE_ON          = 12;
    public static final int STATE_TURNING_OFF = 13;

    public static final int SCAN_MODE_NONE = 20;
    public static final int SCAN_MODE_CONNECTABLE = 21;
    public static final int SCAN_MODE_CONNECTABLE_DISCOVERABLE = 23;

    public static final String ACTION_STATE_CHANGED =
            "android.bluetooth.adapter.action.STATE_CHANGED";
    public static final String ACTION_DISCOVERY_STARTED =
            "android.bluetooth.adapter.action.DISCOVERY_STARTED";
    public static final String ACTION_DISCOVERY_FINISHED =
            "android.bluetooth.adapter.action.DISCOVERY_FINISHED";
    public static final String ACTION_SCAN_MODE_CHANGED =
            "android.bluetooth.adapter.action.SCAN_MODE_CHANGED";
    public static final String ACTION_REQUEST_ENABLE =
            "android.bluetooth.adapter.action.REQUEST_ENABLE";
    public static final String ACTION_REQUEST_DISCOVERABLE =
            "android.bluetooth.adapter.action.REQUEST_DISCOVERABLE";
    public static final String EXTRA_STATE = "android.bluetooth.adapter.extra.STATE";
    public static final String EXTRA_PREVIOUS_STATE =
            "android.bluetooth.adapter.extra.PREVIOUS_STATE";
    public static final String EXTRA_SCAN_MODE = "android.bluetooth.adapter.extra.SCAN_MODE";

    // The remaining public constants, completing the class against the
    // android.jar API-30 reference in android-emulator/. Broadcast actions,
    // extras and state codes are plain values with no device dependency, so
    // they are mirrored verbatim -- an app's BroadcastReceiver filter simply
    // never matches, which is what a device with Bluetooth off would do.
    public static final String ACTION_CONNECTION_STATE_CHANGED =
            "android.bluetooth.adapter.action.CONNECTION_STATE_CHANGED";
    public static final String ACTION_LOCAL_NAME_CHANGED =
            "android.bluetooth.adapter.action.LOCAL_NAME_CHANGED";
    public static final String EXTRA_CONNECTION_STATE =
            "android.bluetooth.adapter.extra.CONNECTION_STATE";
    public static final String EXTRA_PREVIOUS_CONNECTION_STATE =
            "android.bluetooth.adapter.extra.PREVIOUS_CONNECTION_STATE";
    public static final String EXTRA_DISCOVERABLE_DURATION =
            "android.bluetooth.adapter.extra.DISCOVERABLE_DURATION";
    public static final String EXTRA_LOCAL_NAME =
            "android.bluetooth.adapter.extra.LOCAL_NAME";
    public static final String EXTRA_PREVIOUS_SCAN_MODE =
            "android.bluetooth.adapter.extra.PREVIOUS_SCAN_MODE";

    /** AOSP's "no value" sentinel for the int extras above. */
    public static final int ERROR = Integer.MIN_VALUE;

    public static final int STATE_DISCONNECTED = 0;
    public static final int STATE_CONNECTING = 1;
    public static final int STATE_CONNECTED = 2;
    public static final int STATE_DISCONNECTING = 3;

    public static boolean checkBluetoothAddress(String address) {
        return address != null && address.matches("([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}");
    }

    // No radio: discovery never starts and no devices are ever bonded. These
    // mirror the AOSP signatures so apps that obtain a non-null adapter (e.g.
    // via BluetoothManager.getAdapter in a future Bluetooth-bridged build)
    // degrade gracefully instead of hitting NoSuchMethodError. getRemoteDevice
    // is pure address-to-handle math (no hardware) so it returns a real handle.
    public synchronized boolean startDiscovery() {
        if (!isEnabled() || discovery != 0) return false;
        long id = com.macapk.loader.NativeBluetooth.listen((kind, address, name, value, status) -> callbacks.post(() -> {
            if (discovery == 0) return;
            if (kind == 1) {
                BluetoothDevice device = new BluetoothDevice(address);
                com.macapk.loader.NativeBluetooth.broadcast(new android.content.Intent(BluetoothDevice.ACTION_FOUND)
                    .putExtra(BluetoothDevice.EXTRA_DEVICE, device)
                    .putExtra(BluetoothDevice.EXTRA_NAME, name)
                    .putExtra(BluetoothDevice.EXTRA_CLASS, device.getBluetoothClass())
                    .putExtra(BluetoothDevice.EXTRA_RSSI, (short)status));
            } else if (kind == 2) {
                long done = discovery; discovery = 0;
                com.macapk.loader.NativeBluetooth.forget(done);
                com.macapk.loader.NativeBluetooth.broadcast(new android.content.Intent(ACTION_DISCOVERY_FINISHED));
            }
        }));
        discovery = id;
        if (!com.macapk.loader.NativeBluetooth.discover(id, true)) {
            discovery = 0; com.macapk.loader.NativeBluetooth.forget(id); return false;
        }
        com.macapk.loader.NativeBluetooth.broadcast(new android.content.Intent(ACTION_DISCOVERY_STARTED));
        return true;
    }
    public int getScanMode() { return SCAN_MODE_NONE; }

    public java.util.Set<BluetoothDevice> getBondedDevices() {
        return new java.util.HashSet<>(hostDevices(0, false));
    }

    public BluetoothDevice getRemoteDevice(String address) {
        if (!checkBluetoothAddress(address)) {
            throw new IllegalArgumentException("Bluetooth address must be valid: " + address);
        }
        return new BluetoothDevice(address);
    }

    public BluetoothDevice getRemoteDevice(byte[] address) {
        if (address == null || address.length != 6) {
            throw new IllegalArgumentException("Bluetooth address must have 6 bytes");
        }
        StringBuilder sb = new StringBuilder(17);
        for (int i = 0; i < 6; i++) {
            if (i != 0) sb.append(':');
            sb.append(String.format("%02X", address[i] & 0xFF));
        }
        return new BluetoothDevice(sb.toString());
    }

    private final android.bluetooth.le.BluetoothLeScanner scanner = new android.bluetooth.le.BluetoothLeScanner();
    public android.bluetooth.le.BluetoothLeScanner getBluetoothLeScanner() { return isEnabled() ? scanner : null; }

    /**
     * Null, matching getBluetoothLeScanner() above: there is no Bluetooth
     * bridge, so there is no advertiser. AOSP returns null here whenever the
     * adapter is off or the controller cannot advertise, so callers already
     * handle it -- and a non-null advertiser would let an app believe it had
     * started broadcasting.
     */
    public android.bluetooth.le.BluetoothLeAdvertiser getBluetoothLeAdvertiser() {
        return null;
    }

    public boolean isMultipleAdvertisementSupported() { return false; }
    public boolean isLeExtendedAdvertisingSupported() { return false; }
    public boolean isLePeriodicAdvertisingSupported() { return false; }
    public boolean isOffloadedScanBatchingSupported() { return false; }

    /** AOSP reports the controller's extended-advertising payload limit. There
     *  is no controller, so 0 -- an app sizing a payload against this cannot
     *  conclude that a larger one would have fit. */
    public int getLeMaximumAdvertisingDataLength() { return 0; }

    /**
     * The pre-API-21 LE scan API. AOSP returns false when the scan could not
     * be started, which is our permanent state -- and false is what stops an
     * app waiting for an onLeScan that cannot come.
     */
    @Deprecated
    public boolean startLeScan(LeScanCallback callback) { return startLeScan(null, callback); }

    /** @see #startLeScan(LeScanCallback) */
    @Deprecated
    public synchronized boolean startLeScan(java.util.UUID[] serviceUuids, LeScanCallback callback) {
        if (callback == null || !isEnabled() || legacyScans.containsKey(callback)) return false;
        android.bluetooth.le.ScanCallback scan = new android.bluetooth.le.ScanCallback() {
            @Override public void onScanResult(int type, android.bluetooth.le.ScanResult result) {
                if (serviceUuids != null) {
                    java.util.List<android.os.ParcelUuid> seen = result.getScanRecord().getServiceUuids();
                    if (seen == null) return;
                    for (java.util.UUID required : serviceUuids) if (!seen.contains(new android.os.ParcelUuid(required))) return;
                }
                callback.onLeScan(result.getDevice(), result.getRssi(), result.getScanRecord().getBytes());
            }
        };
        legacyScans.put(callback, scan); getBluetoothLeScanner().startScan(scan); return true;
    }

    /** A removal: no scan is running, so there is nothing to stop. */
    @Deprecated
    public synchronized void stopLeScan(LeScanCallback callback) {
        android.bluetooth.le.ScanCallback scan = legacyScans.remove(callback);
        if (scan != null) scanner.stopScan(scan);
    }

    /**
     * The pre-API-21 LE scan callback. Never invoked here, but it is a class
     * STRUCTURE dependency for any app that declares
     * `implements BluetoothAdapter.LeScanCallback` -- resolved when that class
     * is DEFINED, so a missing interface aborts it on load.
     */
    @Deprecated
    public interface LeScanCallback {
        void onLeScan(BluetoothDevice device, int rssi, byte[] scanRecord);
    }
    public boolean isLe2MPhySupported() { return false; }
    /** LE Audio is not exposed by the host bridge (BluetoothStatusCodes). */
    public int isLeAudioSupported() { return 11; }
    public int isLeAudioBroadcastSourceSupported() { return 11; }
    public int isLeAudioBroadcastAssistantSupported() { return 11; }
    public boolean isLeCodedPhySupported() { return false; }
    public boolean isOffloadedFilteringSupported() { return false; }

    public int getProfileConnectionState(int profile) {
        return hostDevices(profile, true).isEmpty() ? BluetoothProfile.STATE_DISCONNECTED : BluetoothProfile.STATE_CONNECTED;
    }

    public boolean getProfileProxy(android.content.Context context,
            BluetoothProfile.ServiceListener listener, int profile) {
        if (listener == null || !com.macapk.loader.NativeBluetooth.available()) return false;
        BluetoothProfile proxy = profile == BluetoothProfile.A2DP ? new BluetoothA2dp()
            : profile == BluetoothProfile.HEADSET ? new BluetoothHeadset() : null;
        if (proxy == null) return false;
        callbacks.post(() -> listener.onServiceConnected(profile, proxy));
        return true;
    }

    public void closeProfileProxy(int profile, BluetoothProfile proxy) {}

    public BluetoothServerSocket listenUsingInsecureRfcommWithServiceRecord(String name, java.util.UUID uuid)
            throws java.io.IOException {
        throw new java.io.IOException("Mac.apk: no Bluetooth radio");
    }

    /** @see #listenUsingInsecureRfcommWithServiceRecord -- same, secure. */
    public BluetoothServerSocket listenUsingRfcommWithServiceRecord(String name,
            java.util.UUID uuid) throws java.io.IOException {
        throw new java.io.IOException("Mac.apk: no Bluetooth radio");
    }

    /** L2CAP channel listen (API 29). No radio, so the same honest IOException
     *  as the RFCOMM twins -- never a socket that cannot carry traffic. */
    public BluetoothServerSocket listenUsingL2capChannel() throws java.io.IOException {
        throw new java.io.IOException("Mac.apk: no Bluetooth radio");
    }

    /** @see #listenUsingL2capChannel */
    public BluetoothServerSocket listenUsingInsecureL2capChannel() throws java.io.IOException {
        throw new java.io.IOException("Mac.apk: no Bluetooth radio");
    }
}

