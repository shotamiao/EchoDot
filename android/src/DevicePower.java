package me.echodot.presence;

import android.Manifest;
import android.bluetooth.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.*;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * The service only creates listeners for enabled fields. A sample runs on
 * Pulse's serial worker. Nothing from the Bluetooth stack is persisted.
 */
final class DevicePower {
    private static final UUID BATTERY=UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb");
    private static final UUID LEVEL=UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb");
    // Best-effort AOSP notifications. Delivery varies by Android build. Only
    // accept these signals from a privileged Bluetooth service, never apps.
    private static final String BATTERY_EVENT="android.bluetooth.device.action.BATTERY_LEVEL_CHANGED";
    private static final String BATTERY_EXTRA="android.bluetooth.device.extra.BATTERY_LEVEL";
    private static final String SYSTEM_BT="android.permission.BLUETOOTH_PRIVILEGED";
    private final Context ctx;
    private final Runnable changed;
    private boolean listeningPower,listeningAudio;
    private volatile Hint hint;

    DevicePower(Context context, Runnable changed) {
        this.ctx=context;
        this.changed=changed;
    }

    static boolean allowed(Context c) {
        return Build.VERSION.SDK_INT<31 ||
            c.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)==PackageManager.PERMISSION_GRANTED;
    }

    private static final class Hint {
        final BluetoothDevice device;
        final int value;
        final long time=SystemClock.elapsedRealtime();
        Hint(BluetoothDevice device,int value) { this.device=device; this.value=value; }
    }

    private final BroadcastReceiver batteryEvents=new BroadcastReceiver() {
        private int lastPercent=-1, lastStatus=-1, lastPlug=-1;
        @Override public void onReceive(Context context,Intent intent) {
            if (!listeningPower) return;
            int level=intent.getIntExtra(BatteryManager.EXTRA_LEVEL,-1);
            int scale=intent.getIntExtra(BatteryManager.EXTRA_SCALE,-1);
            int percent=level>=0 && scale>0 && level<=scale ? (int)(100L*level/scale) : -1;
            int status=intent.getIntExtra(BatteryManager.EXTRA_STATUS,-1);
            int plug=intent.getIntExtra(BatteryManager.EXTRA_PLUGGED,-1);
            // Ignore temperature, voltage and duplicate battery broadcasts.
            boolean different=percent!=lastPercent || status!=lastStatus || plug!=lastPlug;
            lastPercent=percent;
            lastStatus=status;
            lastPlug=plug;
            if (different && !isInitialStickyBroadcast()) changed.run();
        }
    };
    private final BroadcastReceiver audioEvents=new BroadcastReceiver() {
        @Override public void onReceive(Context context,Intent intent) {
            String action=intent.getAction();
            if (!listeningAudio || !allowed(ctx)) return;
            try {
                if (BATTERY_EVENT.equals(action)) {
                    BluetoothDevice source=Build.VERSION.SDK_INT>=33 ?
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE,BluetoothDevice.class) :
                        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                    if (source==null || !headphones(source)) return;
                    int percent=intent.getIntExtra(BATTERY_EXTRA,-1);
                    hint=percent>=0 && percent<=100 ? new Hint(source,percent) : null;
                } else if (BluetoothAdapter.ACTION_STATE_CHANGED.equals(action) ||
                           intent.getIntExtra(BluetoothProfile.EXTRA_STATE,-1)==BluetoothProfile.STATE_DISCONNECTED) {
                    hint=null;
                }
                changed.run();
            } catch (RuntimeException ignored) { hint=null; }
        }
    };

    void watch(boolean power,boolean headset) {
        boolean audio=headset && allowed(ctx);
        if (power==listeningPower && audio==listeningAudio) return;
        if (listeningPower) try { ctx.unregisterReceiver(batteryEvents); } catch (IllegalArgumentException ignored) {}
        if (listeningAudio) try { ctx.unregisterReceiver(audioEvents); } catch (IllegalArgumentException ignored) {}
        listeningPower=listeningAudio=false;
        if (!audio) hint=null;
        if (power) {
            IntentFilter f=new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
            try {
                if (Build.VERSION.SDK_INT>=33) ctx.registerReceiver(batteryEvents,f,Context.RECEIVER_NOT_EXPORTED);
                else ctx.registerReceiver(batteryEvents,f);
                listeningPower=true;
            } catch (RuntimeException ignored) {}
        }
        if (audio) {
            IntentFilter f=new IntentFilter();
            f.addAction(BATTERY_EVENT);
            f.addAction(BluetoothAdapter.ACTION_STATE_CHANGED);
            f.addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED);
            f.addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED);
            if (Build.VERSION.SDK_INT>=33) f.addAction(BluetoothLeAudio.ACTION_LE_AUDIO_CONNECTION_STATE_CHANGED);
            try {
                if (Build.VERSION.SDK_INT>=33)
                    ctx.registerReceiver(audioEvents,f,SYSTEM_BT,null,Context.RECEIVER_EXPORTED);
                else ctx.registerReceiver(audioEvents,f,SYSTEM_BT,null);
                listeningAudio=true;
            } catch (RuntimeException ignored) {}
        }
    }

    Beacon.Reading sample(boolean power, boolean headset) {
        Beacon.Reading r=new Beacon.Reading();
        if (power) try {
            Intent info=ctx.registerReceiver(null,new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (info!=null && info.getBooleanExtra(BatteryManager.EXTRA_PRESENT,true)) {
                int status=info.getIntExtra(BatteryManager.EXTRA_STATUS,BatteryManager.BATTERY_STATUS_UNKNOWN);
                int plugged=info.getIntExtra(BatteryManager.EXTRA_PLUGGED,-1);
                String state=status==BatteryManager.BATTERY_STATUS_CHARGING ? "charging" :
                    status==BatteryManager.BATTERY_STATUS_FULL ? "full" :
                    plugged>0 ? "plugged" : plugged==0 ? "battery" : "unknown";
                r.power(info.getIntExtra(BatteryManager.EXTRA_LEVEL,-1),
                    info.getIntExtra(BatteryManager.EXTRA_SCALE,-1),state);
            }
        } catch (RuntimeException ignored) {}
        if (headset && allowed(ctx)) try {
            r.headset=audioBattery();
        } catch (RuntimeException unavailable) {
            r.headset=Beacon.ABSENT;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
        return r;
    }

    private static boolean headphones(BluetoothDevice d) {
        BluetoothClass type=d.getBluetoothClass();
        if (type==null) return false;
        int code=type.getDeviceClass();
        return code==BluetoothClass.Device.AUDIO_VIDEO_HEADPHONES ||
               code==BluetoothClass.Device.AUDIO_VIDEO_WEARABLE_HEADSET ||
               code==BluetoothClass.Device.AUDIO_VIDEO_HANDSFREE;
    }

    // Query profiles in parallel. Close even late callbacks. Never enumerate
    // paired or nearby devices. Plain speakers, watches and keyboards are not
    // candidates for the public headphone indicator.
    private Set<BluetoothDevice> connected(BluetoothAdapter adapter) throws InterruptedException {
        int[] profiles=Build.VERSION.SDK_INT>=33 ?
            new int[]{BluetoothProfile.A2DP,BluetoothProfile.HEADSET,BluetoothProfile.LE_AUDIO} :
            new int[]{BluetoothProfile.A2DP,BluetoothProfile.HEADSET};
        Set<BluetoothDevice> matches=new LinkedHashSet<>();
        CountDownLatch ready=new CountDownLatch(profiles.length);
        BluetoothProfile.ServiceListener listener=new BluetoothProfile.ServiceListener() {
            @Override public void onServiceConnected(int profile,BluetoothProfile proxy) {
                try {
                    for (BluetoothDevice device:proxy.getConnectedDevices()) {
                        if (headphones(device)) synchronized (matches) { matches.add(device); }
                    }
                } catch (RuntimeException ignored) {
                } finally {
                    try { adapter.closeProfileProxy(profile,proxy); } catch (RuntimeException ignored) {}
                    ready.countDown();
                }
            }
            @Override public void onServiceDisconnected(int profile) {}
        };
        for (int profile:profiles) {
            try {
                if (!adapter.getProfileProxy(ctx.getApplicationContext(),listener,profile)) ready.countDown();
            } catch (RuntimeException ignored) { ready.countDown(); }
        }
        ready.await(1100,TimeUnit.MILLISECONDS);
        synchronized (matches) { return new LinkedHashSet<>(matches); }
    }

    private int audioBattery() throws InterruptedException {
        BluetoothManager manager=ctx.getSystemService(BluetoothManager.class);
        BluetoothAdapter adapter=manager==null ? null : manager.getAdapter();
        if (adapter==null || !adapter.isEnabled()) return Beacon.ABSENT;
        Set<BluetoothDevice> devices=connected(adapter);
        if (devices.isEmpty()) return Beacon.ABSENT;
        Hint level=hint;
        if (level!=null && devices.contains(level.device) && SystemClock.elapsedRealtime()-level.time<180000L)
            return level.value;
        // A classic audio link alone is not consent to start a BLE link.
        // Attach a short-lived GATT client only to an already connected peer.
        try {
            for (BluetoothDevice d:manager.getConnectedDevices(BluetoothProfile.GATT)) {
                if (devices.contains(d) && d.getBondState()==BluetoothDevice.BOND_BONDED)
                    return new BatteryRead().read(ctx,d);
            }
        } catch (RuntimeException ignored) {}
        return Beacon.CONNECTED;
    }

    private static final class BatteryRead extends BluetoothGattCallback {
        private final CountDownLatch done=new CountDownLatch(1);
        private volatile int value=Beacon.CONNECTED;
        int read(Context ctx,BluetoothDevice device) throws InterruptedException {
            BluetoothGatt link=device.connectGatt(ctx.getApplicationContext(),false,this,BluetoothDevice.TRANSPORT_LE);
            if (link==null) return Beacon.CONNECTED;
            try {
                return done.await(1600,TimeUnit.MILLISECONDS) ? value : Beacon.CONNECTED;
            } finally {
                done.countDown();
                try { link.close(); } catch (RuntimeException ignored) {}
            }
        }
        @Override public void onConnectionStateChange(BluetoothGatt g,int status,int state) {
            if (done.getCount()==0) return;
            try {
                if (status==BluetoothGatt.GATT_SUCCESS && state==BluetoothProfile.STATE_CONNECTED &&
                        g.discoverServices()) return;
            } catch (RuntimeException ignored) {}
            // A failed GATT read says nothing about the existing audio link.
            done.countDown();
        }
        @Override public void onServicesDiscovered(BluetoothGatt g,int status) {
            if (done.getCount()==0) return;
            try {
                BluetoothGattService service=status==BluetoothGatt.GATT_SUCCESS ? g.getService(BATTERY) : null;
                BluetoothGattCharacteristic c=service==null ? null : service.getCharacteristic(LEVEL);
                if (c!=null && (c.getProperties()&BluetoothGattCharacteristic.PROPERTY_READ)!=0 &&
                        g.readCharacteristic(c)) return;
            } catch (RuntimeException ignored) {}
            done.countDown();
        }
        private void result(BluetoothGattCharacteristic c,byte[] bytes,int status) {
            if (done.getCount()==0) return;
            if (status==BluetoothGatt.GATT_SUCCESS && LEVEL.equals(c.getUuid()) &&
                bytes!=null && bytes.length==1 && (bytes[0]&255)<=100) value=bytes[0]&255;
            done.countDown();
        }
        @Override public void onCharacteristicRead(BluetoothGatt g,BluetoothGattCharacteristic c,int status) {
            result(c,c.getValue(),status);
        }
        @Override public void onCharacteristicRead(BluetoothGatt g,BluetoothGattCharacteristic c,byte[] bytes,int status) {
            result(c,bytes,status);
        }
    }
}
