package app.micdrop;
import android.app.*; import android.bluetooth.*; import android.bluetooth.le.*;
import android.content.*; import android.graphics.drawable.GradientDrawable; import android.os.*;
import android.view.*; import android.widget.*; import java.io.ByteArrayOutputStream; import java.util.*;

public class Main extends Activity {
  final Handler ui = new Handler(Looper.getMainLooper());
  TextView status, log; Button connect, rec;
  BluetoothGatt gatt; BluetoothLeScanner scanner; BluetoothGattCharacteristic tx;
  final ByteArrayOutputStream rx = new ByteArrayOutputStream();
  boolean ready, recording, scanning; int lastState = -1; AppLog history; int seq = 1, code;
  static final int DEVICE = 0x12345678;

  static UUID id(String s){ return UUID.fromString("0000"+s+"-0000-1000-8000-00805f9b34fb"); }

  public void onCreate(Bundle b){
    super.onCreate(b);
    history = new AppLog(this); history.add("App opened");
    final Thread.UncaughtExceptionHandler old = Thread.getDefaultUncaughtExceptionHandler();
    Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler(){
      public void uncaughtException(Thread t, Throwable e){
        history.add("CRASH " + android.util.Log.getStackTraceString(e));
        if(old!=null) old.uncaughtException(t,e);
      }});
    LinearLayout root = new LinearLayout(this); root.setOrientation(1); root.setPadding(60,90,60,40);
    root.setGravity(Gravity.CENTER_HORIZONTAL); root.setBackgroundColor(0xff17202b);
    TextView title = text("Mic Drop", 34, 0xffffffff);
    status = text("Turn on your Action 4, then connect.", 18, 0xffb8c7d9);
    connect = new Button(this); connect.setText("Connect camera");
    connect.setOnClickListener(new View.OnClickListener(){ public void onClick(View v){ start(); }});
    rec = new Button(this); rec.setTextSize(22); rec.setTextColor(0xffffffff); rec.setAllCaps(false);
    rec.setOnClickListener(new View.OnClickListener(){ public void onClick(View v){ record(); }});
    log = text("", 12, 0xff8fa0b5);
    ScrollView sc = new ScrollView(this); sc.addView(log);
    root.addView(title); root.addView(status); root.addView(connect);
    LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(600,600); p.setMargins(0,60,0,60);
    Button save = new Button(this); save.setText("Save log");
    save.setOnClickListener(new View.OnClickListener(){ public void onClick(View v){
      String name = history.saveToDownloads();
      Toast.makeText(Main.this, name==null?"Couldn't save the log":"Saved to Downloads: "+name, Toast.LENGTH_LONG).show(); }});
    root.addView(rec,p); root.addView(save); root.addView(sc);
    setContentView(root); draw();
  }
  TextView text(String s,int size,int color){ TextView t=new TextView(this); t.setText(s); t.setTextSize(size);
    t.setTextColor(color); t.setGravity(Gravity.CENTER); t.setPadding(0,10,0,20); return t; }
  void say(final String s){ ui.post(new Runnable(){ public void run(){ status.setText(s); note(s); }}); }
  void note(final String s){ history.add(s); ui.post(new Runnable(){ public void run(){ log.append(SystemClock.elapsedRealtime()/100/10.0+"  "+s+"\n"); }}); }
  void draw(){
    GradientDrawable d = new GradientDrawable(); d.setShape(GradientDrawable.OVAL);
    d.setColor(!ready?0xff445366: recording?0xff7d1f2a:0xffe5384b); d.setStroke(18,0xffffffff);
    rec.setBackground(d); rec.setEnabled(ready); rec.setText(recording?"Stop":"Record");
  }

  void start(){
    List<String> need = new ArrayList<>();
    String[] perms = Build.VERSION.SDK_INT>=31 ? new String[]{"android.permission.BLUETOOTH_SCAN","android.permission.BLUETOOTH_CONNECT","android.permission.ACCESS_COARSE_LOCATION","android.permission.ACCESS_FINE_LOCATION"}
      : new String[]{"android.permission.ACCESS_FINE_LOCATION"};
    for(String x:perms) if(checkSelfPermission(x)!=0) need.add(x);
    if(!need.isEmpty()){ requestPermissions(need.toArray(new String[0]),1); return; }
    BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
    if(a==null || !a.isEnabled()){ say("Turn on Bluetooth, then tap Connect camera."); return; }
    close(); scanner = a.getBluetoothLeScanner(); scanning = true; say("Looking for your camera…");
    scanner.startScan(null, new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), found);
    ui.postDelayed(timeout, 15000);
  }
  public void onRequestPermissionsResult(int r,String[] p,int[] g){
    for(int x:g) if(x!=0){ say("Allow Nearby devices and Location in app settings."); return; }
    if(g.length>0) start();
  }
  final Runnable timeout = new Runnable(){ public void run(){ if(!ready){ close(); say("No connection. Keep the camera on and close by, close DJI Mimo, then try again."); }}};
  void stopScan(){ if(scanning){ scanning=false; scanner.stopScan(found); } }
  void close(){ ui.removeCallbacks(timeout); stopScan(); if(gatt!=null){ gatt.close(); gatt=null; }
    ready=false; recording=false; lastState=-1; rx.reset(); draw(); }
  protected void onDestroy(){ close(); super.onDestroy(); }

  final ScanCallback found = new ScanCallback(){
    public void onScanResult(int t, ScanResult r){
      if(!scanning || r.getScanRecord()==null) return;
      byte[] m = r.getScanRecord().getManufacturerSpecificData(0x08AA);
      if(m==null || m.length<3 || (m[2]&255)!=0xFA) return;
      stopScan(); say("Camera found. Connecting…");
      gatt = r.getDevice().connectGatt(Main.this,false,cb,BluetoothDevice.TRANSPORT_LE);
    }
    public void onScanFailed(int e){ say("Scan failed ("+e+"). Toggle Bluetooth and retry."); }
  };

  final BluetoothGattCallback cb = new BluetoothGattCallback(){
    public void onConnectionStateChange(final BluetoothGatt g,final int st,final int s){
      ui.post(new Runnable(){ public void run(){
        if(g!=gatt) return;
        if(s==BluetoothProfile.STATE_CONNECTED){ if(!g.requestMtu(247)) g.discoverServices(); }
        else if(s==BluetoothProfile.STATE_DISCONNECTED){ close(); say("Camera disconnected (code "+st+")."); }
      }});
    }
    public void onMtuChanged(BluetoothGatt g,int m,int s){ g.discoverServices(); }
    public void onServicesDiscovered(BluetoothGatt g,int s){
      BluetoothGattService sv = g.getService(id("fff0"));
      if(sv==null){ say("Camera control service not found."); return; }
      BluetoothGattCharacteristic n = sv.getCharacteristic(id("fff4")); tx = sv.getCharacteristic(id("fff5"));
      g.setCharacteristicNotification(n,true);
      BluetoothGattDescriptor d = n.getDescriptor(id("2902"));
      d.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE); g.writeDescriptor(d);
    }
    public void onDescriptorWrite(BluetoothGatt g,BluetoothGattDescriptor d,int s){ ui.post(new Runnable(){ public void run(){ pair(); }}); }
    public void onCharacteristicChanged(BluetoothGatt g,BluetoothGattCharacteristic c){
      final byte[] v = c.getValue().clone();
      ui.post(new Runnable(){ public void run(){ receive(v); }});
    }
  };

  void send(int set,int cmd,int type,byte[] payload,int s){
    if(gatt==null || tx==null) return;
    tx.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE);
    byte[] frame = Frame.build(set,cmd,type,payload,s); history.add("TX "+hex(frame));
    tx.setValue(frame);
    if(!gatt.writeCharacteristic(tx)) note("Send failed "+set+"/"+cmd);
  }
  void pair(){
    boolean paired = getPreferences(0).getBoolean("paired",false);
    code = new Random().nextInt(10000);
    byte[] p = new byte[33]; Frame.le(p,0,DEVICE,4); p[4]=6;
    byte[] mac={0x38,0x34,0x56,0x78,(byte)0x9A,(byte)0xBC}; System.arraycopy(mac,0,p,5,6);
    p[26]=(byte)(paired?0:1); Frame.le(p,27,code,2);
    say(paired?"Reconnecting…":"Approve on the camera. Code "+String.format("%04d",code));
    send(0,0x19,2,p,seq++);
    ui.removeCallbacks(timeout); ui.postDelayed(timeout,30000);
  }
  void record(){
    byte[] p = new byte[9]; Frame.le(p,0,0x33FF0000,4); p[4]=(byte)(recording?1:0);
    note(recording?"Sent stop":"Sent record"); send(0x1D,0x03,1,p,seq++);
  }
  void receive(byte[] v){
    rx.write(v,0,v.length); byte[] b = rx.toByteArray(); int i=0;
    while(i<b.length){
      if((b[i]&255)!=0xAA){ i++; continue; }
      if(b.length-i<3) break;
      int len = ((b[i+1]&255)|((b[i+2]&255)<<8)) & 0x3FF;
      if(len<18){ i++; continue; }
      if(b.length-i<len) break;
      byte[] f = Arrays.copyOfRange(b,i,i+len);
      if(Frame.valid(f)){ if(f[12]!=0x1D || f[13]!=0x02) history.add("RX "+hex(f)); handle(f); i+=len; }
      else { history.add("Bad checksum "+hex(f)); i++; }
    }
    rx.reset(); rx.write(b,i,b.length-i);
  }
  static String hex(byte[] b){ StringBuilder s = new StringBuilder(); for(byte x:b) s.append(String.format("%02x",x&255)); return s.toString(); }
  void handle(byte[] f){
    int type=f[3]&255, s=(f[8]&255)|((f[9]&255)<<8), set=f[12]&255, cmd=f[13]&255;
    byte[] p = Arrays.copyOfRange(f,14,f.length-4);
    if(set==0 && cmd==0x19){
      if((type&0x20)!=0){ if(p.length>4 && p[4]!=0){ close(); say("Camera refused the connection."); } return; }
      if(p.length<29 || p[26]!=2) return;
      if(p[27]!=0 || p[28]!=0){ close(); getPreferences(0).edit().clear().apply(); say("Pairing was rejected. Try again."); return; }
      byte[] a = new byte[9]; Frame.le(a,0,DEVICE,4); send(0,0x19,0x20,a,s);
      getPreferences(0).edit().putBoolean("paired",true).apply();
      ready=true; ui.removeCallbacks(timeout); draw(); say("Connected to camera");
      ui.postDelayed(new Runnable(){ public void run(){ send(0x1D,0x05,0,new byte[]{3,20,0,0,0,0},seq++); }},400);
    } else if(set==0x1D && cmd==0x02 && p.length>=38){
      if((p[1]&255)!=lastState){ lastState=p[1]&255; history.add("Camera mode "+(p[0]&255)+", state "+lastState); }
      boolean now = p[1]==3;
      if(now!=recording){ recording=now; note(now?"Camera started recording":"Camera stopped recording"); draw(); }
      status.setText((recording?"Recording  "+((p[5]&255)|((p[6]&255)<<8))+" s":"Camera ready")+"\nBattery "+(p[37]&255)+"%");
    } else if(set==0x1D && cmd==0x03 && p.length>0) note("Camera reply to record command: "+(p[0]&255));
  }
}
