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
    getWindow().setStatusBarColor(BG); getWindow().setNavigationBarColor(BG);
    final SharedPreferences prefs = getSharedPreferences("sound",0);
    LinearLayout screen = column(); screen.setBackgroundColor(BG); screen.setPadding(dp(16),dp(16),dp(16),dp(8));
    LinearLayout head = new LinearLayout(this); head.setGravity(Gravity.CENTER_VERTICAL);
    ImageView logo = new ImageView(this); logo.setImageResource(getApplicationInfo().icon); head.addView(logo,dp(40),dp(40));
    TextView title = text("  Mic Drop",24,WHITE); title.setTypeface(null,1); head.addView(title);
    head.addView(text("  v"+AppLog.version(this),12,GREY)); screen.addView(head);

    final LinearLayout home = column(), sound = column();
    LinearLayout cam = card(home); cam.addView(label("Camera")); camText=text("Not connected",13,GREY); cam.addView(camText);
    connect = pill("Connect", true, new View.OnClickListener(){ public void onClick(View v){
      if(gatt!=null||scanning){ close(); say("Camera disconnected."); } else start(); }}); cam.addView(connect);
    LinearLayout m = card(home); m.addView(label("Phone mic")); micText=text("",13,GREY); m.addView(micText);
    meter = new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal); tint(false); m.addView(meter,-1,dp(12));
    clipText = text("",12,RED); m.addView(clipText);
    timer = text("00:00",48,WHITE); timer.setGravity(Gravity.CENTER); home.addView(timer);

    LinearLayout g = card(sound); g.addView(label("Gain")); final TextView gainText=text("",13,GREY); g.addView(gainText);
    gain = new SeekBar(this); gain.setMax(24); g.addView(gain,-1,dp(40));
    gain.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
      public void onProgressChanged(SeekBar b,int v,boolean user){ int db=v-12; gainText.setText((db>0?"+":"")+db+" dB");
        mic.gainDb=db; prefs.edit().putInt("gain",db).apply(); }
      public void onStartTrackingTouch(SeekBar b){} public void onStopTrackingTouch(SeekBar b){} });
    LinearLayout f = card(sound); lowCut = new Switch(this); lowCut.setText("Low cut (reduce rumble)"); lowCut.setTextColor(WHITE); lowCut.setTextSize(16);
    f.addView(lowCut,-1,dp(48));
    lowCut.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener(){
      public void onCheckedChanged(CompoundButton b,boolean on){ mic.lowCut=on; prefs.edit().putBoolean("cut",on).apply(); }});
    sound.addView(text("With gain or low cut on, the original audio is saved too.",12,GREY));
    sound.addView(pill("Pair a Bluetooth mic", false, new View.OnClickListener(){ public void onClick(View v){
      startActivity(new Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)); }}));
    sound.addView(pill("Save log", false, new View.OnClickListener(){ public void onClick(View v){
      String name = history.saveToDownloads();
      Toast.makeText(Main.this, name==null?"Couldn't save the log":"Saved to Downloads: "+name, Toast.LENGTH_LONG).show(); }}));
    log = text("",11,GREY); sound.addView(log); sound.setVisibility(View.GONE);

    LinearLayout pages = column(); pages.addView(home); pages.addView(sound);
    ScrollView sc = new ScrollView(this); sc.addView(pages); screen.addView(sc,new LinearLayout.LayoutParams(-1,0,1));

    LinearLayout bar = new LinearLayout(this); bar.setGravity(Gravity.CENTER_VERTICAL); bar.setPadding(dp(16),dp(8),dp(8),dp(8));
    bar.setBackground(shape(0xff282828,12));
    status = text("Turn on your Action 4, then connect.",13,WHITE); bar.addView(status,new LinearLayout.LayoutParams(0,-2,1));
    rec = new Button(this); rec.setTextSize(13); rec.setAllCaps(false); rec.setTypeface(null,1); rec.setStateListAnimator(null); rec.setPadding(0,0,0,0);
    rec.setOnClickListener(new View.OnClickListener(){ public void onClick(View v){ record(); }});
    bar.addView(rec,dp(72),dp(72)); screen.addView(bar);
    LinearLayout tabs = new LinearLayout(this); final TextView t1=tab("Record"), t2=tab("Sound"); t2.setTextColor(GREY);
    View.OnClickListener pick = new View.OnClickListener(){ public void onClick(View v){
      boolean first=v==t1; home.setVisibility(first?View.VISIBLE:View.GONE); sound.setVisibility(first?View.GONE:View.VISIBLE);
      t1.setTextColor(first?WHITE:GREY); t2.setTextColor(first?GREY:WHITE); }};
    t1.setOnClickListener(pick); t2.setOnClickListener(pick);
    tabs.addView(t1,new LinearLayout.LayoutParams(0,dp(48),1)); tabs.addView(t2,new LinearLayout.LayoutParams(0,dp(48),1));
    screen.addView(tabs); setContentView(screen);
    mic = new Recorder(this, new Recorder.Listener(){
      public void level(int p, boolean clipped){ meter.setProgress(p);
        if(clipped){ tint(true); clipText.setText("Clipped. Lower the gain on the mic or here."); } }
      public void failed(String why){ stopAudio(); mic.stop(); showMic(); draw(); say(why); }});
    ((android.media.AudioManager)getSystemService(AUDIO_SERVICE)).registerAudioDeviceCallback(new android.media.AudioDeviceCallback(){
      public void onAudioDevicesAdded(android.media.AudioDeviceInfo[] d){
        if(mic.recording()) return;
        for(android.media.AudioDeviceInfo x:d) if(x.isSource() && (!mic.ready() || (Recorder.usb(x) && !mic.onUsb()))){ openMic(); break; } }
      public void onAudioDevicesRemoved(android.media.AudioDeviceInfo[] d){
        for(android.media.AudioDeviceInfo x:d) if(x.isSource() && (Recorder.usb(x)||Recorder.bt(x))){
          if(mic.present()) return; boolean lost=mic.recording(); stopAudio(); openMic(); if(lost) say("A mic disconnected. Phone audio stopped and was saved."); return; }
      }}, ui);
    int saved=prefs.getInt("gain",0); gain.setProgress(saved==-12?1:0); gain.setProgress(saved+12); mic.gainDb=prefs.getInt("gain",0);
    lowCut.setChecked(prefs.getBoolean("cut",false));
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
    tint(false); clipText.setText(""); since=SystemClock.elapsedRealtime(); note("Audio started "+mic.name+", gain "+mic.gainDb+" dB, low cut "+mic.lowCut); say("Recording to Music/Mic Drop"); ui.post(tick); draw();
  }
  void stopAudio(){
    if(!mic.recording()) return;
    mic.endTake(); ui.removeCallbacks(tick); note("Audio saved "+mic.name+", clipped "+mic.takeClipped); say("Saved "+mic.name); draw();
  }
  final Runnable tick = new Runnable(){ public void run(){ long s=(SystemClock.elapsedRealtime()-since)/1000;
    timer.setText(String.format("%02d:%02d",s/60,s%60)); ui.postDelayed(this,500); }};
  static final int BG=0xff000000, CARD=0xff121212, WHITE=0xffffffff, GREY=0xffa7a7a7, MINT=0xff5ee6b5, RED=0xffff453a;
  SeekBar gain; Switch lowCut; TextView clipText;
  int dp(int v){ return (int)(v*getResources().getDisplayMetrics().density); }
  GradientDrawable shape(int color,int radius){ GradientDrawable d=new GradientDrawable(); d.setColor(color); d.setCornerRadius(dp(radius)); return d; }
  LinearLayout column(){ LinearLayout c=new LinearLayout(this); c.setOrientation(1); return c; }
  LinearLayout card(LinearLayout root){ LinearLayout c=column(); c.setPadding(dp(16),dp(12),dp(16),dp(12)); c.setBackground(shape(CARD,12));
    LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2); p.topMargin=dp(12); root.addView(c,p); return c; }
  Button pill(String s,boolean primary,View.OnClickListener l){ Button b=new Button(this); b.setText(s); b.setAllCaps(false); b.setTypeface(null,1);
    b.setTextColor(primary?BG:WHITE); b.setBackground(shape(primary?MINT:0xff2a2a2a,24)); b.setStateListAnimator(null); b.setOnClickListener(l);
    LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,dp(48)); p.topMargin=dp(12); b.setLayoutParams(p); return b; }
  TextView text(String s,int size,int color){ TextView t=new TextView(this); t.setText(s); t.setTextSize(size); t.setTextColor(color); t.setPadding(0,dp(4),0,dp(4)); return t; }
  TextView label(String s){ TextView t=text(s,18,WHITE); t.setTypeface(null,1); return t; }
  TextView tab(String s){ TextView t=text(s,14,WHITE); t.setTypeface(null,1); t.setGravity(Gravity.CENTER); return t; }
  void tint(boolean clipped){ meter.setProgressTintList(android.content.res.ColorStateList.valueOf(clipped?RED:MINT)); }
  void say(final String s){ ui.post(new Runnable(){ public void run(){ status.setText(s); note(s); }}); }
  void note(final String s){ history.add(s); ui.post(new Runnable(){ public void run(){ log.setText("Last event: "+s); }}); }
  void draw(){
    boolean audio = mic!=null && mic.recording(), on = recording || audio, usable = ready||on;
    rec.setBackground(shape(!usable?0xff404040: on?RED:MINT, on?16:36)); rec.setEnabled(usable);
    rec.setTextColor(usable&&!on?BG:WHITE); rec.setText(on?"Stop":"Record");
    connect.setText(scanning?"Cancel":gatt!=null?"Disconnect":"Connect");
    if(!ready) camText.setText("Not connected");
    gain.setEnabled(!audio); lowCut.setEnabled(!audio);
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
