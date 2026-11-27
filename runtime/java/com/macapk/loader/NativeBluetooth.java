package com.macapk.loader;

import android.app.ActivityThread;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/** Host Bluetooth transport. Device protocols remain in the Android app. */
public final class NativeBluetooth {
    private NativeBluetooth() {}
    public interface Listener {
        void onEvent(int kind, String key, String detail, byte[] value, int status);
    }
    private static final AtomicLong next = new AtomicLong(1);
    private static final ConcurrentHashMap<Long, Listener> listeners = new ConcurrentHashMap<>();
    private static volatile int lastState = -1;
    public static long listen(Listener listener) {
        long id = next.getAndIncrement(); listeners.put(id, listener); return id;
    }
    public static void forget(long id) { listeners.remove(id); }
    public static boolean available() {
        try { return nativeState() != -3; } catch (UnsatisfiedLinkError e) { return false; }
    }
    public static int state() {
        try { return nativeState(); } catch (UnsatisfiedLinkError e) { return -3; }
    }
    public static void broadcast(Intent intent) {
        new Handler(Looper.getMainLooper()).post(() -> {
            android.app.Application app = ActivityThread.currentApplication();
            if (app != null) app.sendBroadcast(intent);
        });
    }
    // JNI callbacks never invoke app code on the Cocoa/Bluetooth worker thread.
    private static void onNativeEvent(long id, int kind, String key, String detail,
            byte[] value, int status) {
        if (id == 0) {
            if (kind == 0) {
                int previous = lastState; lastState = status;
                if (previous != -1 && previous != status)
                    broadcast(new Intent(android.bluetooth.BluetoothAdapter.ACTION_STATE_CHANGED)
                        .putExtra(android.bluetooth.BluetoothAdapter.EXTRA_STATE, status)
                        .putExtra(android.bluetooth.BluetoothAdapter.EXTRA_PREVIOUS_STATE, previous));
            } else if (kind == 6) {
                int profile = Integer.parseInt(detail);
                String action = profile == 2 ? android.bluetooth.BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED
                    : profile == 1 ? android.bluetooth.BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED
                    : status == 2 ? android.bluetooth.BluetoothDevice.ACTION_ACL_CONNECTED
                                  : android.bluetooth.BluetoothDevice.ACTION_ACL_DISCONNECTED;
                broadcast(new Intent(action).putExtra(android.bluetooth.BluetoothDevice.EXTRA_DEVICE,
                    new android.bluetooth.BluetoothDevice(key))
                    .putExtra(android.bluetooth.BluetoothProfile.EXTRA_STATE, status)
                    .putExtra(android.bluetooth.BluetoothProfile.EXTRA_PREVIOUS_STATE, status == 2 ? 0 : 2));
            }
            return;
        }
        Listener listener = listeners.get(id);
        if (listener != null) listener.onEvent(kind, key, detail, value, status);
    }
    public static native int nativeState();
    public static native String[] devices(int profile, boolean connectedOnly);
    public static native String name(String address);
    public static native int info(String address, int field);
    public static native String[] uuids(String address);
    public static native boolean discover(long listener, boolean start);
    public static native boolean fetchUuids(String address, long listener);
    public static native long socketCreate(String address, String uuid, boolean secure);
    public static native void socketConnect(long socket) throws java.io.IOException;
    public static native int socketRead(long socket, byte[] bytes, int offset, int count)
            throws java.io.IOException;
    public static native void socketWrite(long socket, byte[] bytes, int offset, int count)
            throws java.io.IOException;
    public static native int socketInfo(long socket, int field);
    public static native void socketClose(long socket);
    public static native boolean scan(long listener, boolean start);
    public static native boolean gattConnect(long listener, String address);
    public static native void gattClose(long listener);
    public static native boolean gattOperation(long listener, int operation, String key,
            byte[] value, int argument);
}
