// Read-only view of macOS A2DP connections; audio routing stays with macOS.
package android.bluetooth;

import java.util.Collections;
import java.util.List;

public final class BluetoothA2dp implements BluetoothProfile {

    public static final String ACTION_CONNECTION_STATE_CHANGED =
            "android.bluetooth.a2dp.profile.action.CONNECTION_STATE_CHANGED";
    public static final String ACTION_PLAYING_STATE_CHANGED =
            "android.bluetooth.a2dp.profile.action.PLAYING_STATE_CHANGED";

    public static final int STATE_PLAYING = 10;
    public static final int STATE_NOT_PLAYING = 11;

    BluetoothA2dp() {}

    public boolean isA2dpPlaying(BluetoothDevice device) { return false; }

    @Override public int getConnectionState(BluetoothDevice device) { return BluetoothAdapter.hostConnection(device, 2); }

    @Override public List<BluetoothDevice> getConnectedDevices() { return BluetoothAdapter.hostDevices(2, true); }

    @Override public List<BluetoothDevice> getDevicesMatchingConnectionStates(int[] states) {
        return BluetoothAdapter.matching(2, states);
    }
}
