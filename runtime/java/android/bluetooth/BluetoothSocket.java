package android.bluetooth;

import com.macapk.loader.NativeBluetooth;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Objects;
import java.util.UUID;

/** Android RFCOMM stream socket backed by the host's Bluetooth channel. */
public class BluetoothSocket implements Closeable {
    public static final int TYPE_RFCOMM = 1, TYPE_SCO = 2, TYPE_L2CAP = 3;
    private final BluetoothDevice device;
    private final UUID uuid;
    private final boolean secure;
    private volatile long socket;
    private volatile boolean closed;
    private boolean connecting;
    public BluetoothSocket() { device = null; uuid = null; secure = false; }
    BluetoothSocket(BluetoothDevice device, UUID uuid, boolean secure) {
        this.device = Objects.requireNonNull(device);
        this.uuid = Objects.requireNonNull(uuid);
        this.secure = secure;
    }
    public void connect() throws IOException {
        long id;
        synchronized (this) {
            if (closed) throw new IOException("Bluetooth socket is closed");
            if (connecting || socket != 0) throw new IOException("Bluetooth socket already connecting or connected");
            if (device == null || !NativeBluetooth.available()) throw new IOException("macOS Bluetooth is unavailable");
            connecting = true;
            socket = id = NativeBluetooth.socketCreate(device.getAddress(), uuid.toString(), secure);
        }
        try { NativeBluetooth.socketConnect(id); }
        finally { synchronized (this) { connecting = false; } }
    }
    private long connected() throws IOException {
        long id = socket;
        if (closed || id == 0 || NativeBluetooth.socketInfo(id, 0) == 0)
            throw new IOException("Bluetooth socket is closed or not connected");
        return id;
    }
    private final InputStream input = new InputStream() {
        @Override public int read() throws IOException {
            byte[] byteValue = new byte[1];
            return read(byteValue,0,1) < 0 ? -1 : byteValue[0] & 255;
        }
        @Override public int read(byte[] bytes, int offset, int count) throws IOException {
            Objects.checkFromIndexSize(offset, count, bytes.length);
            if (count == 0) return 0;
            long id = socket;
            if (closed || id == 0) throw new IOException("Bluetooth socket is closed or not connected");
            return NativeBluetooth.socketRead(id, bytes, offset, count);
        }
        @Override public int available() throws IOException { return NativeBluetooth.socketInfo(connected(), 2); }
        @Override public void close() throws IOException { BluetoothSocket.this.close(); }
    };
    private final OutputStream output = new OutputStream() {
        @Override public void write(int b) throws IOException { write(new byte[]{(byte)b},0,1); }
        @Override public void write(byte[] bytes,int offset,int count) throws IOException {
            Objects.checkFromIndexSize(offset,count,bytes.length);
            NativeBluetooth.socketWrite(connected(),bytes,offset,count);
        }
        @Override public void close() throws IOException { BluetoothSocket.this.close(); }
    };
    public InputStream getInputStream() throws IOException { return input; }
    public OutputStream getOutputStream() throws IOException { return output; }
    public boolean isConnected() { long id=socket; return !closed && id!=0 && NativeBluetooth.socketInfo(id,0)!=0; }
    public BluetoothDevice getRemoteDevice() { return device; }
    public int getConnectionType() { return TYPE_RFCOMM; }
    public int getMaxTransmitPacketSize() { return socket==0 ? 0 : NativeBluetooth.socketInfo(socket,1); }
    public int getMaxReceivePacketSize() { return getMaxTransmitPacketSize(); }
    @Override public void close() throws IOException {
        long id;
        synchronized(this) { if(closed) return; closed=true; id=socket; socket=0; }
        if(id!=0) NativeBluetooth.socketClose(id);
    }
}
