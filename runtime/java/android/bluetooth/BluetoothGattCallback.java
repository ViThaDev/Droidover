// Android GATT callbacks. Modern value callbacks delegate to legacy overrides.
package android.bluetooth;

public abstract class BluetoothGattCallback {

    public BluetoothGattCallback() {}

    public void onConnectionStateChange(BluetoothGatt gatt, int status, int newState) {}
    public void onServicesDiscovered(BluetoothGatt gatt, int status) {}
    public void onCharacteristicRead(BluetoothGatt gatt,
            BluetoothGattCharacteristic characteristic, int status) {}
    public void onCharacteristicRead(BluetoothGatt gatt,
            BluetoothGattCharacteristic characteristic, byte[] value, int status) { onCharacteristicRead(gatt, characteristic, status); }
    public void onCharacteristicWrite(BluetoothGatt gatt,
            BluetoothGattCharacteristic characteristic, int status) {}
    public void onCharacteristicChanged(BluetoothGatt gatt,
            BluetoothGattCharacteristic characteristic) {}
    public void onCharacteristicChanged(BluetoothGatt gatt,
            BluetoothGattCharacteristic characteristic, byte[] value) { onCharacteristicChanged(gatt, characteristic); }
    public void onDescriptorRead(BluetoothGatt gatt,
            BluetoothGattDescriptor descriptor, int status) {}
    public void onDescriptorWrite(BluetoothGatt gatt,
            BluetoothGattDescriptor descriptor, int status) {}
    public void onReliableWriteCompleted(BluetoothGatt gatt, int status) {}
    public void onReadRemoteRssi(BluetoothGatt gatt, int rssi, int status) {}
    public void onMtuChanged(BluetoothGatt gatt, int mtu, int status) {}
    public void onPhyUpdate(BluetoothGatt gatt, int txPhy, int rxPhy, int status) {}
    public void onPhyRead(BluetoothGatt gatt, int txPhy, int rxPhy, int status) {}
}
