package me.echodot.presence;

import android.Manifest;
import android.app.KeyguardManager;
import android.hardware.display.DisplayManager;
import android.view.Display;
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

    static int fields(SharedPreferences prefs) {
        int selected=0;
        for(int bit=1;bit<=Beacon.SYNC;bit<<=1)
            if((bit&Beacon.ALL)!=0 && prefs.getBoolean("detail_"+bit,false))selected|=bit;
        return selected;
    }
    Beacon.Reading sample(boolean power, boolean headset,int fields) {
        Beacon.Reading r=new Beacon.Reading();
        r.fields=fields;
        r.sendPercent=power;
        if(r.enabled(Beacon.UPTIME))r.uptime=SystemClock.elapsedRealtime()/1000;
        if(r.enabled(Beacon.LOCK))try {
            KeyguardManager lock=ctx.getSystemService(KeyguardManager.class);
            if(lock!=null)r.locked=lock.isKeyguardLocked()?1:0;
        } catch(RuntimeException ignored) {}
        if(r.enabled(Beacon.SCREEN))try {
            Display display=ctx.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
            if(display!=null)switch(display.getState()) {
                case Display.STATE_ON: r.screen="on";break;
                case Display.STATE_OFF:r.screen="off";break;
                case Display.STATE_DOZE:case Display.STATE_DOZE_SUSPEND:r.screen="dim";break;
                default:break;
            }
        } catch(RuntimeException ignored) {}
        if (power || r.enabled(Beacon.POWER)) try {
            Intent info=ctx.registerReceiver(null,new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (info!=null && info.getBooleanExtra(BatteryManager.EXTRA_PRESENT,true)) {
                int status=info.getIntExtra(BatteryManager.EXTRA_STATUS,BatteryManager.BATTERY_STATUS_UNKNOWN);
                int plugged=info.getIntExtra(BatteryManager.EXTRA_PLUGGED,-1);
                String state=status==BatteryManager.BATTERY_STATUS_CHARGING ? "charging" :
                    status==BatteryManager.BATTERY_STATUS_FULL ? "full" :
                    plugged>0 ? "plugged" : plugged==0 ? "battery" : "unknown";
                r.power(info.getIntExtra(BatteryManager.EXTRA_LEVEL,-1),
                    info.getIntExtra(BatteryManager.EXTRA_SCALE,-1),state);
                if(r.enabled(Beacon.FAST) && status==BatteryManager.BATTERY_STATUS_CHARGING) {
                    BatteryManager bm=ctx.getSystemService(BatteryManager.class);
                    if(bm!=null)r.fast=Beacon.fastRate(bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW),
                        info.getIntExtra(BatteryManager.EXTRA_VOLTAGE,-1));
                }
            }
        } catch (RuntimeException ignored) {}
        if ((headset || r.enabled(Beacon.AUDIO)) && allowed(ctx)) try {
            int level=audioBattery(r,headset);
            if(headset)r.headset=level;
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

    private int audioBattery(Beacon.Reading r,boolean total) throws InterruptedException {
        BluetoothManager manager=ctx.getSystemService(BluetoothManager.class);
        BluetoothAdapter adapter=manager==null ? null : manager.getAdapter();
        if (adapter==null || !adapter.isEnabled()) return Beacon.ABSENT;
        Set<BluetoothDevice> devices=connected(adapter);
        if (devices.isEmpty()) return Beacon.ABSENT;
        Hint level=hint;
        boolean recent=level!=null && devices.contains(level.device) && SystemClock.elapsedRealtime()-level.time<180000L;
        if(recent && !r.enabled(Beacon.AUDIO))return level.value;
        // Stay on a single headset. No discovery, pairing or BLE connection
        // to devices that only have a classic audio link.
        try {
            for(BluetoothDevice d:manager.getConnectedDevices(BluetoothProfile.GATT)) {
                if(!devices.contains(d) || (recent && !level.device.equals(d)) ||
                    d.getBondState()!=BluetoothDevice.BOND_BONDED)continue;
                int percent=new BatteryRead().read(ctx,d,r,total && !recent);
                return recent?level.value:percent;
            }
        } catch(RuntimeException ignored) {}
        return recent?level.value:Beacon.CONNECTED;
    }

    // Read at most four labelled Battery Service instances on the same
    // already connected GATT peer. Instance order never defines left/right.
    private static final class BatteryRead extends BluetoothGattCallback {
        private static final UUID FORMAT=UUID.fromString("00002904-0000-1000-8000-00805f9b34fb");
        private static final UUID DESCRIPTION=UUID.fromString("00002901-0000-1000-8000-00805f9b34fb");
        private final CountDownLatch done=new CountDownLatch(1);
        private final java.util.List<BluetoothGattCharacteristic> items=new java.util.ArrayList<>();
        private final int[] parts={-1,-1,-1};
        private int index=-1,part,phase,value=Beacon.CONNECTED,fields;
        private boolean needTotal;
        int read(Context ctx,BluetoothDevice device,Beacon.Reading r,boolean total) throws InterruptedException {
            fields=r.fields;
            needTotal=total;
            BluetoothGatt link=device.connectGatt(ctx.getApplicationContext(),false,this,BluetoothDevice.TRANSPORT_LE);
            if(link==null)return Beacon.CONNECTED;
            try {
                done.await(2600,TimeUnit.MILLISECONDS);
                synchronized(this) {
                    done.countDown();
                    System.arraycopy(parts,0,r.parts,0,3);
                    return value;
                }
            } finally {
                done.countDown();
                try {link.close();} catch(RuntimeException ignored) {}
            }
        }
        @Override public void onConnectionStateChange(BluetoothGatt g,int status,int state) {
            if(done.getCount()==0)return;
            try {
                if(status==BluetoothGatt.GATT_SUCCESS && state==BluetoothProfile.STATE_CONNECTED &&
                        g.discoverServices())return;
            } catch(RuntimeException ignored) {}
            done.countDown();
        }
        @Override public synchronized void onServicesDiscovered(BluetoothGatt g,int status) {
            if(done.getCount()==0)return;
            try {
                if(status==BluetoothGatt.GATT_SUCCESS)for(BluetoothGattService service:g.getServices()) {
                    if(!BATTERY.equals(service.getUuid())) continue;
                    BluetoothGattCharacteristic c=service.getCharacteristic(LEVEL);
                    if(c!=null && (c.getProperties()&BluetoothGattCharacteristic.PROPERTY_READ)!=0)items.add(c);
                    if(items.size()==4)break;
                }
                next(g);
            } catch(RuntimeException ignored) {done.countDown();}
        }
        private void next(BluetoothGatt g) {
            index++;
            phase=0;
            part=-1;
            step(g);
        }
        private void step(BluetoothGatt g) {
            if(done.getCount()==0)return;
            if(index>=items.size()) {done.countDown();return;}
            BluetoothGattCharacteristic c=items.get(index);
            try {
                while(phase<2) {
                    BluetoothGattDescriptor d=c.getDescriptor(phase++==0?FORMAT:DESCRIPTION);
                    if(d!=null && g.readDescriptor(d))return;
                }
                boolean identified=part>=0 && (fields&(Beacon.LEFT<<part))!=0;
                boolean overall=part==-1 && needTotal && items.size()==1;
                if((identified || overall) && g.readCharacteristic(c))return;
            } catch(RuntimeException ignored) {}
            next(g);
        }
        private synchronized void descriptor(BluetoothGatt g,BluetoothGattDescriptor d,int status,byte[] bytes) {
            if(done.getCount()==0 || index<0 || index>=items.size() || d.getCharacteristic()!=items.get(index))return;
            if(status==BluetoothGatt.GATT_SUCCESS && bytes!=null) {
                int found=-1;
                if(FORMAT.equals(d.getUuid()) && bytes.length==7 && bytes[4]==1)
                    found=Beacon.partByCode((bytes[5]&255)|((bytes[6]&255)<<8));
                else if(DESCRIPTION.equals(d.getUuid()) && bytes.length<64)
                    found=Beacon.partByText(new String(bytes,java.nio.charset.StandardCharsets.UTF_8));
                if(found>=0)part=part==-1 || part==found?found:-2;
            }
            step(g);
        }
        @Override public void onDescriptorRead(BluetoothGatt g,BluetoothGattDescriptor d,int status) {
            descriptor(g,d,status,d.getValue());
        }
        @Override public void onDescriptorRead(BluetoothGatt g,BluetoothGattDescriptor d,int status,byte[] bytes) {
            descriptor(g,d,status,bytes);
        }
        private synchronized void result(BluetoothGatt g,BluetoothGattCharacteristic c,byte[] bytes,int status) {
            if(done.getCount()==0 || index<0 || index>=items.size() || c!=items.get(index))return;
            if(status==BluetoothGatt.GATT_SUCCESS && bytes!=null && bytes.length==1 && (bytes[0]&255)<=100) {
                int p=bytes[0]&255;
                if(part>=0)parts[part]=parts[part]==-1?p:-2;
                else if(part==-1 && items.size()==1)value=p;
            }
            next(g);
        }
        @Override public void onCharacteristicRead(BluetoothGatt g,BluetoothGattCharacteristic c,int status) {
            result(g,c,c.getValue(),status);
        }
        @Override public void onCharacteristicRead(BluetoothGatt g,BluetoothGattCharacteristic c,byte[] bytes,int status) {
            result(g,c,bytes,status);
        }
    }
}
