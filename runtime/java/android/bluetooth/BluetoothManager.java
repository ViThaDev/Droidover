// Android Bluetooth service entry point backed by the host adapter.
package android.bluetooth;

import android.content.Context;

public final class BluetoothManager {

    public BluetoothManager() {}
    public BluetoothManager(Context context) {}

    /** AOSP getAdapter(): the singleton BluetoothAdapter (may be null when no
     *  Bluetooth hardware is present, which is our case). */
    public BluetoothAdapter getAdapter() {
        return BluetoothAdapter.getDefaultAdapter();
    }

    /** AOSP getConnectionState(device, profile): STATE_DISCONNECTED (0) since
     *  nothing can be connected without a radio. */
    public int getConnectionState(BluetoothDevice device, int profile) {
        return BluetoothAdapter.hostConnection(device, profile);
    }

    /** AOSP getConnectedDevices(profile): no devices. */
    public java.util.List<BluetoothDevice> getConnectedDevices(int profile) {
        return BluetoothAdapter.hostDevices(profile, true);
    }

    /**
     * AOSP openGattServer(): opens a GATT SERVER (this device acting as a BLE
     * peripheral) and returns null if it could not be opened. There is no
     * Bluetooth bridge, so null -- which is AOSP's own documented failure
     * return, and the only answer that does not hand the app a server object
     * whose addService() would silently never advertise anything.
     */
    public BluetoothGattServer openGattServer(Context context,
            BluetoothGattServerCallback callback) {
        return null;
    }

    /** AOSP getDevicesMatchingConnectionStates: no devices. */
    public java.util.List<BluetoothDevice> getDevicesMatchingConnectionStates(
            int profile, int[] states) {
        return BluetoothAdapter.matching(profile, states);
    }
}
