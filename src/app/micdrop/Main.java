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
  String camera;
  final LinkedHashMap<String,BluetoothDevice> cameras = new LinkedHashMap<>();
  final List<String> labels = new ArrayList<>();

  static UUID id(String s){ return UUID.fromString("0000"+s+"-0000-1000-8000-00805f9b34fb"); }

  Recorder mic; TextView camText, micText, timer; ProgressBar meter; long since;
  public void onCreate(Bundle b){
    super.onCreate(b);
    history = new AppLog(this); history.add("App opened");
    final Thread.UncaughtExceptionHandler old = Thread.getDefaultUncaughtExceptionHandler();
    Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler(){
      public void uncaughtException(Thread t, Throwable e){
        history.add("CRASH " + android.util.Log.getStackTraceString(e));
        if(old!=null) old.uncaughtException(t,e);
      }});
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    getWindow().setStatusBarColor(0xff000000); getWindow().setNavigationBarColor(0xff000000);
    LinearLayout root = new LinearLayout(this); root.setOrientation(1); root.setPadding(dp(24),dp(32),dp(24),dp(16));
    root.setBackgroundColor(0xff000000);
    TextView title = text("Mic Drop",28,0xffffffff); title.setTypeface(null,1); root.addView(title);
    status = text("Turn on your Action 4, then connect.",14,0xff8b919b); root.addView(status);
    LinearLayout cam = card(root); cam.addView(text("Camera",16,0xffffffff)); camText=text("Not connected",13,0xff8b919b); cam.addView(camText);
    connect = pill("Connect", new View.OnClickListener(){ public void onClick(View v){
      if(gatt!=null||scanning){ close(); camText.setText("Not connected"); say("Camera disconnected."); } else start(); }});
    cam.addView(connect);
    LinearLayout m = card(root); m.addView(text("Phone mic",16,0xffffffff)); micText=text("",13,0xff8b919b); m.addView(micText);
    meter = new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
    meter.setProgressTintList(android.content.res.ColorStateList.valueOf(0xff5ee6b5)); m.addView(meter,-1,dp(12));
    m.addView(pill("Pair a Bluetooth mic", new View.OnClickListener(){ public void onClick(View v){
      startActivity(new Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)); }}));
    timer = text("00:00",40,0xffffffff); timer.setGravity(Gravity.CENTER); root.addView(timer);
    rec = new Button(this); rec.setTextSize(18); rec.setTextColor(0xffffffff); rec.setAllCaps(false); rec.setStateListAnimator(null);
    rec.setOnClickListener(new View.OnClickListener(){ public void onClick(View v){ record(); }});
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(112),dp(112)); lp.gravity=Gravity.CENTER_HORIZONTAL; lp.setMargins(0,dp(8),0,dp(16));
    root.addView(rec,lp);
    root.addView(pill("Save log", new View.OnClickListener(){ public void onClick(View v){
      String name = history.saveToDownloads();
      Toast.makeText(Main.this, name==null?"Couldn't save the log":"Saved to Downloads: "+name, Toast.LENGTH_LONG).show(); }}));
    log = text("",10,0xff555b66); root.addView(log);
    ScrollView sc = new ScrollView(this); sc.setFillViewport(true); sc.setBackgroundColor(0xff000000); sc.addView(root);
    setContentView(sc);
    mic = new Recorder(this, new Recorder.Listener(){
      public void level(int p){ meter.setProgress(p); }
      public void failed(String why){ stopAudio(); mic.stop(); showMic(); draw(); say(why); }});
    ((android.media.AudioManager)getSystemService(AUDIO_SERVICE)).registerAudioDeviceCallback(new android.media.AudioDeviceCallback(){
      public void onAudioDevicesAdded(android.media.AudioDeviceInfo[] d){
        if(mic.recording()) return;
        for(android.media.AudioDeviceInfo x:d) if(x.isSource() && (!mic.ready() || (Recorder.usb(x) && !mic.onUsb()))){ openMic(); break; } }
      public void onAudioDevicesRemoved(android.media.AudioDeviceInfo[] d){
        for(android.media.AudioDeviceInfo x:d) if(x.isSource() && (Recorder.usb(x)||Recorder.bt(x))){
          if(mic.present()) return; boolean lost=mic.recording(); stopAudio(); openMic(); if(lost) say("A mic disconnected. Phone audio stopped and was saved."); return; }
      }}, ui);
    draw();
  }
  protected void onStart(){ super.onStart(); openMic(); }
  protected void onStop(){ if(mic.recording()){ stopAudio(); say("Phone audio stopped because Mic Drop left the screen."); } mic.stop(); super.onStop(); }
  void openMic(){
    if(checkSelfPermission("android.permission.RECORD_AUDIO")==0) mic.start();
    showMic();
  }
  void showMic(){ String d=mic.ready()?mic.describe():null; micText.setText(d!=null?d:"No external mic. Plug in the receiver or pair a mic, and allow the microphone."); if(d==null) meter.setProgress(0); }
  void startAudio(){
    if(mic.recording()) return;
    if(!mic.beginTake()){ say("Phone audio is not recording. Check the mic."); return; }
    since=SystemClock.elapsedRealtime(); note("Audio started "+mic.name); say("Recording to Music/Mic Drop"); ui.post(tick); draw();
  }
  void stopAudio(){
    if(!mic.recording()) return;
    mic.endTake(); ui.removeCallbacks(tick); note("Audio saved "+mic.name); say("Saved "+mic.name); draw();
  }
  final Runnable tick = new Runnable(){ public void run(){ long s=(SystemClock.elapsedRealtime()-since)/1000;
    timer.setText(String.format("%02d:%02d",s/60,s%60)); ui.postDelayed(this,500); }};
  int dp(int v){ return (int)(v*getResources().getDisplayMetrics().density); }
  GradientDrawable shape(int color,int radius){ GradientDrawable d=new GradientDrawable(); d.setColor(color); d.setCornerRadius(dp(radius)); return d; }
  LinearLayout card(LinearLayout root){ LinearLayout c=new LinearLayout(this); c.setOrientation(1); c.setPadding(dp(16),dp(8),dp(16),dp(12));
    c.setBackground(shape(0xff16181c,16)); LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2); p.setMargins(0,dp(8),0,dp(4)); root.addView(c,p); return c; }
  Button pill(String label,View.OnClickListener l){ Button b=new Button(this); b.setText(label); b.setAllCaps(false); b.setTextColor(0xffffffff);
    b.setBackground(shape(0xff2a2e35,24)); b.setStateListAnimator(null); b.setOnClickListener(l);
    LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,dp(44)); p.topMargin=dp(8); b.setLayoutParams(p); return b; }
  TextView text(String s,int size,int color){ TextView t=new TextView(this); t.setText(s); t.setTextSize(size);
    t.setTextColor(color); t.setPadding(0,dp(4),0,dp(4)); return t; }
  void say(final String s){ ui.post(new Runnable(){ public void run(){ status.setText(s); note(s); }}); }
  void note(final String s){ history.add(s); ui.post(new Runnable(){ public void run(){ log.setText(s); }}); }
  void draw(){
    boolean on = recording || (mic!=null && mic.recording()), usable = ready||on;
    GradientDrawable d = shape(usable?0xffff453a:0xff2a2e35, on?28:56); d.setStroke(dp(6),0xffffffff);
    rec.setBackground(d); rec.setEnabled(usable); rec.setText(on?"Stop":"Record");
    connect.setText(scanning?"Cancel":gatt!=null?"Disconnect":"Connect");
    if(!ready) camText.setText("Not connected");
  }

  void start(){
    List<String> need = new ArrayList<>();
    String[] perms = Build.VERSION.SDK_INT>=31 ? new String[]{"android.permission.BLUETOOTH_SCAN","android.permission.BLUETOOTH_CONNECT","android.permission.ACCESS_COARSE_LOCATION","android.permission.ACCESS_FINE_LOCATION","android.permission.RECORD_AUDIO"}
      : new String[]{"android.permission.ACCESS_FINE_LOCATION","android.permission.RECORD_AUDIO"};
    for(String x:perms) if(checkSelfPermission(x)!=0) need.add(x);
    if(!need.isEmpty()){ requestPermissions(need.toArray(new String[0]),1); return; }
    BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
    if(a==null || !a.isEnabled()){ say("Turn on Bluetooth, then tap Connect camera."); return; }
    close(); cameras.clear(); labels.clear(); scanner = a.getBluetoothLeScanner(); scanning = true; say("Looking for cameras…"); draw();
    scanner.startScan(null, new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), found);
    ui.postDelayed(choose, 6000);
  }
  public void onRequestPermissionsResult(int r,String[] p,int[] g){
    for(int x:g) if(x!=0){ say("Allow Nearby devices, Location and Microphone in app settings."); return; }
    if(g.length>0){ openMic(); start(); }
  }
  final Runnable choose = new Runnable(){ public void run(){
    stopScan(); draw();
    if(cameras.isEmpty()){ say("No camera found. Turn it on, close DJI Mimo, then try again."); return; }
    final List<BluetoothDevice> list = new ArrayList<>(cameras.values());
    status.setText("Choose your camera.");
    new AlertDialog.Builder(Main.this).setTitle("Choose your camera")
      .setItems(labels.toArray(new String[0]), new DialogInterface.OnClickListener(){ public void onClick(DialogInterface d,int i){
        camera = list.get(i).getAddress(); say("Connecting…");
        ui.postDelayed(timeout,15000);
        gatt = list.get(i).connectGatt(Main.this,false,cb,BluetoothDevice.TRANSPORT_LE); draw(); }})
      .setNegativeButton("Cancel",null).show();
  }};
  final Runnable timeout = new Runnable(){ public void run(){ if(!ready){ close(); say("No connection. Keep the camera on and close by, close DJI Mimo, then try again."); }}};
  void stopScan(){ if(scanning){ scanning=false; scanner.stopScan(found); } }
  void close(){ ui.removeCallbacks(timeout); ui.removeCallbacks(choose); stopScan(); if(gatt!=null){ gatt.close(); gatt=null; }
    ready=false; recording=false; lastState=-1; rx.reset(); draw(); }
  protected void onDestroy(){ close(); super.onDestroy(); }

  final ScanCallback found = new ScanCallback(){
    public void onScanResult(int t, ScanResult r){
      if(!scanning || r.getScanRecord()==null) return;
      byte[] m = r.getScanRecord().getManufacturerSpecificData(0x08AA);
      if(m==null || m.length<3 || (m[2]&255)!=0xFA) return;
      BluetoothDevice dev = r.getDevice();
      if(cameras.containsKey(dev.getAddress())) return;
      cameras.put(dev.getAddress(), dev);
      String name = r.getScanRecord().getDeviceName();
      labels.add((name==null?"DJI camera "+cameras.size():name)+"  ("+r.getRssi()+" dBm)");
    }
    public void onScanFailed(int e){ say("Scan failed ("+e+"). Toggle Bluetooth and retry."); }
  };

  final BluetoothGattCallback cb = new BluetoothGattCallback(){
    public void onConnectionStateChange(final BluetoothGatt g,final int st,final int s){
      ui.post(new Runnable(){ public void run(){
        if(g!=gatt) return;
        if(s==BluetoothProfile.STATE_CONNECTED){ if(!g.requestMtu(247)) g.discoverServices(); }
        else if(s==BluetoothProfile.STATE_DISCONNECTED){ close(); say("Camera disconnected (code "+st+")."+(mic.recording()?" Phone audio is still recording.":"")); }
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
    byte[] frame = Frame.build(set,cmd,type,payload,s); history.add("TX "+describe(frame));
    tx.setValue(frame);
    if(!gatt.writeCharacteristic(tx)) note("Send failed "+set+"/"+cmd);
  }
  int deviceId(){
    int v = getPreferences(0).getInt("id",0);
    if(v==0){ v = new java.security.SecureRandom().nextInt() | 1; getPreferences(0).edit().putInt("id",v).apply(); }
    return v;
  }
  byte[] mac(){
    String saved = getPreferences(0).getString("mac",null);
    if(saved==null){
      byte[] m = new byte[6]; new java.security.SecureRandom().nextBytes(m); m[0]=(byte)((m[0]&0xFC)|0x02);
      saved = android.util.Base64.encodeToString(m, android.util.Base64.NO_WRAP);
      getPreferences(0).edit().putString("mac",saved).apply();
    }
    return android.util.Base64.decode(saved, android.util.Base64.NO_WRAP);
  }
  void pair(){
    boolean paired = getPreferences(0).getBoolean("paired_"+camera,false);
    code = new java.security.SecureRandom().nextInt(10000);
    byte[] p = new byte[33]; Frame.le(p,0,deviceId(),4); p[4]=6;
    System.arraycopy(mac(),0,p,5,6);
    p[26]=(byte)(paired?0:1); Frame.le(p,27,code,2);
    status.setText(paired?"Reconnecting…":"Approve on the camera. Code "+String.format("%04d",code));
    note(paired?"Reconnecting":"Asking the camera to pair");
    send(0,0x19,2,p,seq++);
    ui.removeCallbacks(timeout); ui.postDelayed(timeout,30000);
  }
  void record(){
    if(recording || mic.recording()){ stopAudio(); if(ready && recording) command(1); return; }
    if(!mic.ready()){
      new AlertDialog.Builder(this).setTitle("No external mic").setMessage("Phone audio will not be recorded.")
        .setPositiveButton("Record camera only", new DialogInterface.OnClickListener(){ public void onClick(DialogInterface d,int i){ command(0); }})
        .setNegativeButton("Cancel",null).show(); return;
    }
    startAudio(); command(0);
    ui.postDelayed(new Runnable(){ public void run(){ if(ready && !recording && mic.recording()) say("The camera hasn't started. Check it. Phone audio is still recording."); }},5000);
  }
  void command(int stop){
    byte[] p = new byte[9]; Frame.le(p,0,0x33FF0000,4); p[4]=(byte)stop;
    note(stop==1?"Sent stop":"Sent record"); send(0x1D,0x03,1,p,seq++);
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
      if(Frame.valid(f)){ if(f[12]!=0x1D || f[13]!=0x02) history.add("RX "+describe(f)); handle(f); i+=len; }
      else { history.add("Bad checksum, length "+f.length); i++; }
    }
    rx.reset(); rx.write(b,i,b.length-i);
  }
  static String hex(byte[] b){ StringBuilder s = new StringBuilder(); for(byte x:b) s.append(String.format("%02x",x&255)); return s.toString(); }
  /** Command set 00 carries pairing data and identifiers, so its contents are never logged. */
  static String describe(byte[] f){
    String head = String.format("%02x/%02x ", f[12]&255, f[13]&255);
    return head + (f[12]==0 ? "(hidden)" : hex(Arrays.copyOfRange(f,14,f.length-4)));
  }
  void handle(byte[] f){
    int type=f[3]&255, s=(f[8]&255)|((f[9]&255)<<8), set=f[12]&255, cmd=f[13]&255;
    byte[] p = Arrays.copyOfRange(f,14,f.length-4);
    if(set==0 && cmd==0x19){
      if((type&0x20)!=0){ if(p.length>4 && p[4]!=0){ close(); say("Camera refused the connection."); } return; }
      if(p.length<29 || p[26]!=2) return;
      if(p[27]!=0 || p[28]!=0){ close(); getPreferences(0).edit().remove("paired_"+camera).apply(); say("Pairing was rejected. Try again."); return; }
      byte[] a = new byte[9]; Frame.le(a,0,deviceId(),4); send(0,0x19,0x20,a,s);
      getPreferences(0).edit().putBoolean("paired_"+camera,true).apply();
      ready=true; ui.removeCallbacks(timeout); draw(); say("Connected to camera");
      ui.postDelayed(new Runnable(){ public void run(){ send(0x1D,0x05,0,new byte[]{3,20,0,0,0,0},seq++); }},400);
    } else if(set==0x1D && cmd==0x02 && p.length>=38){
      if((p[1]&255)!=lastState){ lastState=p[1]&255; history.add("Camera mode "+(p[0]&255)+", state "+lastState); }
      boolean now = p[1]==3;
      if(now!=recording){ recording=now; note(now?"Camera started recording":"Camera stopped recording"); if(now) startAudio(); else stopAudio(); draw(); }
      camText.setText((recording?"Recording":"Ready")+", battery "+(p[37]&255)+"%");
    } else if(set==0x1D && cmd==0x03 && p.length>0) note("Camera reply to record command: "+(p[0]&255));
  }
}
