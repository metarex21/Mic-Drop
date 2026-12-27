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
  String camera; int model;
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

    final LinearLayout home = column(), sound = column(), setup = column(); sessions = column();
    LinearLayout cam = card(home); cam.addView(label("Camera"));
    camImage = new ImageView(this); camImage.setImageResource(getResources().getIdentifier("camera","drawable",getPackageName())); camImage.setVisibility(View.GONE); cam.addView(camImage,-1,dp(96));
    camText=text("Not connected",13,GREY); cam.addView(camText);
    connect = pill("Connect", true, new View.OnClickListener(){ public void onClick(View v){
      if(gatt!=null||scanning){ close(); say("Camera disconnected."); } else start(); }}); cam.addView(connect);
    LinearLayout gps = card(home); gps.addView(label("GPS")); gpsText=text("Checking location…",13,GREY); gps.addView(gpsText);
    gpsFix=pill("Allow location",true,new View.OnClickListener(){ public void onClick(View v){
      if(fine()) startActivity(new Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS)); else askLocation(); }}); gps.addView(gpsFix);
    audioHome=audioSwitch(); home.addView(audioHome,-1,dp(48)); sourceText=text("",12,GREY); home.addView(sourceText);
    gDir=text("",12,GREY); home.addView(gDir); home.addView(pill("Calibrate g-force",false,new View.OnClickListener(){ public void onClick(View v){ calibrate(); }}));
    speedText = text("0",64,WHITE); speedText.setTypeface(null,1); speedText.setGravity(Gravity.CENTER); home.addView(speedText);
    gText = text("km/h",14,GREY); gText.setGravity(Gravity.CENTER); home.addView(gText);
    audioPage=audioSwitch(); sound.addView(audioPage,-1,dp(48)); LinearLayout m = card(sound); m.addView(label("Phone mic")); micText=text("",13,GREY); m.addView(micText);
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
    setup.addView(label("Activity")); setup.addView(text("Sets the fastest speed treated as real when exporting.",12,GREY)); setup.addView(activityPicker());
    setup.addView(text("Time offset for exports, in seconds (+ or -)",12,GREY));
    final EditText off=new EditText(this); off.setTextColor(WHITE); off.setInputType(4098); off.setText(String.valueOf(prefs.getInt("offset",0))); setup.addView(off);
    off.addTextChangedListener(new android.text.TextWatcher(){ public void beforeTextChanged(CharSequence c,int a,int b,int d){} public void onTextChanged(CharSequence c,int a,int b,int d){}
      public void afterTextChanged(android.text.Editable e){ int v=0; try{ v=Integer.parseInt(e.toString()); }catch(Exception ignored){} prefs.edit().putInt("offset",v).apply(); }});
    setup.addView(pill("Battery settings (choose Unrestricted)",false,new View.OnClickListener(){ public void onClick(View v){ battery(); }}));
    setup.addView(pill("Save log", false, new View.OnClickListener(){ public void onClick(View v){
      String name = history.saveToDownloads();
      Toast.makeText(Main.this, name==null?"Couldn't save the log":"Saved to Downloads: "+name, Toast.LENGTH_LONG).show(); }}));
    log = text("",11,GREY); setup.addView(log); sound.setVisibility(View.GONE); setup.setVisibility(View.GONE); sessions.setVisibility(View.GONE);

    LinearLayout pages = column(); pages.addView(home); pages.addView(sessions); pages.addView(sound); pages.addView(setup);
    ScrollView sc = new ScrollView(this); sc.addView(pages); screen.addView(sc,new LinearLayout.LayoutParams(-1,0,1));

    LinearLayout bar = new LinearLayout(this); bar.setGravity(Gravity.CENTER_VERTICAL); bar.setPadding(dp(16),dp(8),dp(8),dp(8));
    bar.setBackground(shape(0xff282828,12));
    status = text("Turn on your Action 4, then connect.",13,WHITE); bar.addView(status,new LinearLayout.LayoutParams(0,-2,1));
    rec = new Button(this); rec.setTextSize(13); rec.setAllCaps(false); rec.setTypeface(null,1); rec.setStateListAnimator(null); rec.setPadding(0,0,0,0);
    rec.setOnClickListener(new View.OnClickListener(){ public void onClick(View v){ record(); }});
    bar.addView(rec,dp(72),dp(72)); screen.addView(bar);
    LinearLayout tabs = new LinearLayout(this);
    final LinearLayout[] page = {home,sessions,sound,setup}; final TextView[] tab = new TextView[4];
    String[] names = {"Record","Sessions","Audio","Settings"};
    for(int i=0;i<4;i++){ final int at=i; tab[i]=tab(names[i]); tab[i].setTextColor(i==0?WHITE:GREY);
      tab[i].setOnClickListener(new View.OnClickListener(){ public void onClick(View v){
        for(int k=0;k<4;k++){ page[k].setVisibility(k==at?View.VISIBLE:View.GONE); tab[k].setTextColor(k==at?WHITE:GREY); }
        if(at==1) listSessions(); }});
      tabs.addView(tab[i],new LinearLayout.LayoutParams(0,dp(48),1)); }
    screen.addView(tabs); setContentView(screen); if(b==null && !fine()) askLocation();
    mic = new Recorder(this, new Recorder.Listener(){
      public void level(int p, boolean clipped){ meter.setProgress(p);
        if(clipped){ tint(true); clipText.setText("Clipped. Lower the gain on the mic or here."); } }
      public void failed(String why){ boolean was=mic.recording(); stopAudio(); mic.stop(); openMic(); draw();
        if(was && Telemetry.active && ++retries<4){ startAudio(); say(why+" Continuing in a new file."); } else say(why); }});
    ((android.media.AudioManager)getSystemService(AUDIO_SERVICE)).registerAudioDeviceCallback(new android.media.AudioDeviceCallback(){
      public void onAudioDevicesAdded(android.media.AudioDeviceInfo[] d){
        if(!mic.recording()) for(android.media.AudioDeviceInfo x:d) if(x.isSource() && (!mic.ready() || Recorder.kind(x)>mic.currentKind())){ openMic(); break; } }
      public void onAudioDevicesRemoved(android.media.AudioDeviceInfo[] d){
        if(!mic.ready() || mic.present()) return;
        boolean was=mic.recording(); stopAudio(); openMic();
        if(was){ startAudio(); say("Mic disconnected. Saved that file and continued on the next mic."); }
      }}, ui);
    int saved=prefs.getInt("gain",0); gain.setProgress(saved==-12?1:0); gain.setProgress(saved+12); mic.gainDb=prefs.getInt("gain",0);
    lowCut.setChecked(prefs.getBoolean("cut",false));
    draw();
  }
  protected void onStart(){ super.onStart(); visible=true; if(!mic.recording()) openMic(); watch(true); watchG(true); ui.post(refresh); }
  public void onBackPressed(){ if(Telemetry.active) moveTaskToBack(true); else super.onBackPressed(); }
  protected void onStop(){ visible=false; if(!mic.recording()) mic.stop(); watch(false); watchG(false); ui.removeCallbacks(refresh); super.onStop(); }
  void openMic(){
    if(checkSelfPermission("android.permission.RECORD_AUDIO")==0) mic.start();
    showMic();
  }
  void showMic(){ String d=mic.ready()?mic.describe():null; micText.setText(d!=null?d:"No external mic. Plug in the receiver or pair a mic, and allow the microphone."); if(d==null) meter.setProgress(0); }
  void startAudio(){
    if(mic.recording() || !wantAudio()) return;
    if(!mic.ready()) openMic();
    if(!mic.beginTake()){ say("Phone audio is not recording. Check the mic."); return; }
    tint(false); clipText.setText(""); since=SystemClock.elapsedRealtime(); Telemetry.hadAudio=true; note("Audio started "+mic.name+", gain "+mic.gainDb+" dB, low cut "+mic.lowCut); say("Recording to Music/Mic Drop"); draw();
  }
  void stopAudio(){
    if(!mic.recording()) return;
    mic.endTake(); note("Audio saved "+mic.name+", clipped "+mic.takeClipped); say("Saved "+mic.name); draw();
  }
  ImageView camImage; TextView gpsText, speedText, gText; LinearLayout sessions;
  double liveSpeed, hz; long lastFix;
  Button gpsFix; int used, seen; float accuracy; String gpsState="";
  boolean fine(){ return checkSelfPermission("android.permission.ACCESS_FINE_LOCATION")==0; }
  boolean hasFix(){ return lastFix>0 && SystemClock.elapsedRealtime()-lastFix<5000; }
  void askLocation(){ requestPermissions(new String[]{"android.permission.ACCESS_FINE_LOCATION","android.permission.ACCESS_COARSE_LOCATION"},3); }
  final android.location.LocationListener live = new android.location.LocationListener(){
    public void onLocationChanged(android.location.Location l){
      long now=l.getElapsedRealtimeNanos()/1000000;
      if(lastFix>0 && now>lastFix) hz=1000.0/(now-lastFix); lastFix=now; liveSpeed=l.getSpeed()*3.6; accuracy=l.getAccuracy();
    }
    public void onProviderEnabled(String p){}
    public void onProviderDisabled(String p){}
    public void onStatusChanged(String p,int s,Bundle b){}
  };
  final android.location.GnssStatus.Callback satellites = new android.location.GnssStatus.Callback(){
    public void onSatelliteStatusChanged(android.location.GnssStatus g){
      seen=g.getSatelliteCount(); used=0; for(int i=0;i<seen;i++) if(g.usedInFix(i)) used++;
    }
  };
  void watch(boolean on){
    android.location.LocationManager lm=getSystemService(android.location.LocationManager.class);
    lm.removeUpdates(live); lm.unregisterGnssStatusCallback(satellites);
    if(on && fine()) try { lm.requestLocationUpdates("gps",0,0,live); lm.registerGnssStatusCallback(satellites,ui); }
    catch(Exception e){ note("GPS start failed: "+e); }
  }
  void showGps(){
    boolean enabled=getSystemService(android.location.LocationManager.class).isProviderEnabled("gps");
    String state, detail; String button=null;
    if(!fine()){ boolean rough=checkSelfPermission("android.permission.ACCESS_COARSE_LOCATION")==0;
      state=rough?"Only approximate location allowed":"Location permission needed"; detail=state+(rough?". Choose Precise.":"."); button="Allow precise location"; }
    else if(!enabled){ state=detail="Location is turned off"; button="Turn on Location"; }
    else if(!hasFix()){ state="Searching"; detail="Searching: "+used+" of "+seen+" satellites in use. Go outside with a clear view of the sky."; }
    else { state="Fix"; detail=String.format("Fix: %.0f m accuracy, %.1f updates a second, %d satellites",accuracy,hz,used); }
    gpsText.setText(detail); gpsFix.setVisibility(button==null?View.GONE:View.VISIBLE); if(button!=null) gpsFix.setText(button);
    if(!state.equals(gpsState)){ gpsState=state; history.add("GPS: "+state+", satellites "+used+"/"+seen); }
  }
  final Runnable refresh = new Runnable(){ public void run(){
    boolean stale=SystemClock.elapsedRealtime()-lastFix>5000;
    showGps(); speedText.setText(String.valueOf(Math.round(stale?0:liveSpeed)));
    gText.setText(Telemetry.active?String.format("km/h, peak %.2f g",Telemetry.peakG):"km/h");
    long s=Telemetry.active?(SystemClock.elapsedRealtime()-Telemetry.since)/1000:0;
    timer.setText(String.format("%02d:%02d",s/60,s%60)); draw(); ui.postDelayed(this,500);
  }};
  Spinner activityPicker(){
    Spinner p=new Spinner(this); p.setBackground(shape(0xff2a2a2a,12));
    p.setAdapter(new ArrayAdapter<String>(this,android.R.layout.simple_spinner_dropdown_item,ACTIVITIES));
    p.setSelection(getSharedPreferences("sound",0).getInt("activity",0));
    p.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
      public void onItemSelected(AdapterView<?> a,View v,int i,long id){ getSharedPreferences("sound",0).edit().putInt("activity",i).apply(); }
      public void onNothingSelected(AdapterView<?> a){} });
    return p;
  }
  static final String[] ACTIVITIES={"Karting (up to 120 km/h)","Cycling (up to 100 km/h)","Trekking (up to 25 km/h)","Other (up to 350 km/h)"};
  static final double[] LIMITS={120,100,25,350};
  void listSessions(){ Sessions.show(this,sessions); }
  void export(java.io.File f,String type,double limit){
    SharedPreferences pr=getSharedPreferences("sound",0);
    try {
      List<double[]> pts=Formats.read(f,limit,pr.getInt("offset",0)*1000L);
      if(pts.isEmpty()){ say("No usable GPS points in this session."); return; }
      byte[] bytes=type.equals("gpx")?Formats.gpx(pts):type.equals("vbo")?Formats.vbo(pts):Formats.fit(pts);
      String name=f.getName().replace(".csv","."+type);
      ContentValues cv=new ContentValues(); cv.put("_display_name",name); cv.put("mime_type","application/octet-stream");
      final android.net.Uri uri=getContentResolver().insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI,cv);
      try(java.io.OutputStream o=getContentResolver().openOutputStream(uri)){ o.write(bytes); }
      new AlertDialog.Builder(this).setMessage(String.format("Saved %s to Downloads. %.2f km, %d points.",name,pts.get(pts.size()-1)[10]/1000,pts.size()))
        .setNegativeButton("Done",null).setPositiveButton("Share",new DialogInterface.OnClickListener(){ public void onClick(DialogInterface d,int i){
          startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("application/octet-stream").putExtra(Intent.EXTRA_STREAM,uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),"Share session")); }}).show();
    } catch(Exception e){ say("Export failed: "+e.getMessage()); }
  }
  Switch audioHome,audioPage; TextView sourceText,gDir; BluetoothDevice target; int retries; boolean asked;
  boolean wantAudio(){ return getSharedPreferences("sound",0).getBoolean("audio",true); }
  Switch audioSwitch(){
    Switch w=new Switch(this); w.setText("Record audio"); w.setTextColor(WHITE); w.setTextSize(16); w.setChecked(wantAudio());
    w.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener(){ public void onCheckedChanged(CompoundButton b,boolean on){
      getSharedPreferences("sound",0).edit().putBoolean("audio",on).apply();
      if(audioHome!=null && audioPage!=null){ audioHome.setChecked(on); audioPage.setChecked(on); } }});
    return w;
  }
  void battery(){ startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,android.net.Uri.parse("package:"+getPackageName()))); }
  /** Step 1 averages gravity while still. Step 2 takes the first firm push as forward. */
  void calibrate(){
    if(Telemetry.active){ say("Stop recording before calibrating."); return; }
    final android.hardware.SensorManager sm=getSystemService(android.hardware.SensorManager.class);
    say("Hold still for 3 seconds.");
    final double[] up=new double[3], fwd=new double[3]; final long begin=SystemClock.elapsedRealtime();
    sm.registerListener(new android.hardware.SensorEventListener(){
      int step=1, pushes=0;
      public void onAccuracyChanged(android.hardware.Sensor a,int b){}
      public void onSensorChanged(android.hardware.SensorEvent e){
        long t=SystemClock.elapsedRealtime()-begin;
        if(t>40000){ sm.unregisterListener(this); say("Calibration timed out. Try again."); return; }
        boolean gravity=e.sensor.getType()==android.hardware.Sensor.TYPE_GRAVITY;
        if(step==1){
          if(gravity) for(int i=0;i<3;i++) up[i]+=e.values[i];
          if(t>3000){ unit(up); step=2; say("Now drive straight and speed up gently."); }
        } else if(!gravity){
          double along=e.values[0]*up[0]+e.values[1]*up[1]+e.values[2]*up[2]; double[] h=new double[3]; double size=0;
          for(int i=0;i<3;i++){ h[i]=e.values[i]-along*up[i]; size+=h[i]*h[i]; }
          if(Math.sqrt(size)>1.2){ for(int i=0;i<3;i++) fwd[i]+=h[i]; pushes++; }
          if(pushes>=40){ sm.unregisterListener(this); unit(fwd);
            String cal=String.format(Locale.US,"%f,%f,%f,%f,%f,%f",fwd[0],fwd[1],fwd[2],fwd[1]*up[2]-fwd[2]*up[1],fwd[2]*up[0]-fwd[0]*up[2],fwd[0]*up[1]-fwd[1]*up[0]);
            getSharedPreferences("sound",0).edit().putString("cal",cal).apply(); say("Calibrated."); watchG(true); }
        }
      }
      void unit(double[] v){ double n=Math.sqrt(v[0]*v[0]+v[1]*v[1]+v[2]*v[2]); if(n>0) for(int i=0;i<3;i++) v[i]/=n; }
      { sm.registerListener(this,sm.getDefaultSensor(android.hardware.Sensor.TYPE_GRAVITY),40000);
        sm.registerListener(this,sm.getDefaultSensor(android.hardware.Sensor.TYPE_LINEAR_ACCELERATION),40000); }
    },sm.getDefaultSensor(android.hardware.Sensor.TYPE_GRAVITY),40000);
  }
  final android.hardware.SensorEventListener gLive=new android.hardware.SensorEventListener(){
    public void onAccuracyChanged(android.hardware.Sensor a,int b){}
    public void onSensorChanged(android.hardware.SensorEvent e){
      String cal=getSharedPreferences("sound",0).getString("cal",null);
      if(cal==null){ gDir.setText("G-force direction not calibrated"); return; }
      String[] c=cal.split(","); double f=0,r=0;
      for(int i=0;i<3;i++){ f+=e.values[i]*Double.parseDouble(c[i])/9.80665; r+=e.values[i]*Double.parseDouble(c[i+3])/9.80665; }
      gDir.setText(String.format("Forward %+.2f g   Right %+.2f g",f,r));
    }};
  void watchG(boolean on){
    android.hardware.SensorManager sm=getSystemService(android.hardware.SensorManager.class); sm.unregisterListener(gLive);
    if(on) sm.registerListener(gLive,sm.getDefaultSensor(android.hardware.Sensor.TYPE_LINEAR_ACCELERATION),200000);
  }
  boolean startSession(){
    if(Telemetry.active) return true;
    if(checkSelfPermission("android.permission.ACCESS_FINE_LOCATION")!=0){
      requestPermissions(new String[]{"android.permission.ACCESS_FINE_LOCATION","android.permission.ACCESS_COARSE_LOCATION","android.permission.RECORD_AUDIO","android.permission.POST_NOTIFICATIONS"},2);
      say("Allow precise location, then tap Record."); return false; }
    Intent service=new Intent(this,Telemetry.class).putExtra("mic",wantAudio() && checkSelfPermission("android.permission.RECORD_AUDIO")==0)
      .putExtra("vehicle",getSharedPreferences("sound",0).getInt("activity",0)!=2);
    if(!asked && !getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName())){ asked=true;
      new AlertDialog.Builder(this).setMessage("Samsung may stop long recordings. After this session, set Mic Drop's battery use to Unrestricted in Settings here.").setPositiveButton("OK",null).show(); }
    Telemetry.hadAudio=false; Telemetry.hadCamera=ready;
    try { startForegroundService(service); } catch(Exception e){ say("Couldn't start logging."); return false; }
    note("Session started"); return true;
  }
  boolean visible, anyway;
  void stopSession(){ stopAudio(); if(!visible && mic!=null) mic.stop(); if(Telemetry.active){ stopService(new Intent(this,Telemetry.class)); say("Session saved."); } }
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
    boolean audio = mic!=null && mic.recording(), on = recording || audio || Telemetry.active, usable = true;
    camImage.setVisibility(ready?View.VISIBLE:View.GONE);
    rec.setBackground(shape(!usable?0xff404040: on?RED:MINT, on?16:36)); rec.setEnabled(usable);
    rec.setTextColor(usable&&!on?BG:WHITE); rec.setText(on?"Stop":"Record");
    connect.setText(scanning?"Cancel":gatt!=null?"Disconnect":"Connect");
    if(!ready) camText.setText("Not connected");
    gain.setEnabled(!audio); lowCut.setEnabled(!audio); audioHome.setEnabled(!on); audioPage.setEnabled(!on);
    sourceText.setText(!wantAudio()?"Audio off":mic!=null&&mic.ready()?mic.describe():"Allow the microphone to record audio");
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
    watch(true); if(r==3){ if(!fine() && !shouldShowRequestPermissionRationale("android.permission.ACCESS_FINE_LOCATION")) battery(); return; }
    if(r==2){ openMic(); return; }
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
        target = list.get(i); camera = list.get(i).getAddress(); say("Connecting…");
        ui.postDelayed(timeout,15000);
        gatt = list.get(i).connectGatt(Main.this,false,cb,BluetoothDevice.TRANSPORT_LE); draw(); }})
      .setNegativeButton("Cancel",null).show();
  }};
  final Runnable timeout = new Runnable(){ public void run(){ if(!ready){ close(); say("No connection. Keep the camera on and close by, close DJI Mimo, then try again."); }}};
  void stopScan(){ if(scanning){ scanning=false; scanner.stopScan(found); } }
  void close(){ ui.removeCallbacks(timeout); ui.removeCallbacks(choose); stopScan(); if(gatt!=null){ gatt.close(); gatt=null; }
    ready=false; recording=false; lastState=-1; rx.reset(); draw(); }
  protected void onDestroy(){ stopSession(); mic.stop(); close(); super.onDestroy(); }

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
        else if(s==BluetoothProfile.STATE_DISCONNECTED){ boolean again=ready && target!=null; close();
          if(again){ gatt=target.connectGatt(Main.this,true,cb,BluetoothDevice.TRANSPORT_LE); say("Camera link lost. Reconnecting…"); draw(); }
          else say("Camera disconnected (code "+st+")."); }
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
    if(recording || mic.recording() || Telemetry.active){ stopSession(); if(ready && recording) command(1); return; }
    if(fine() && !hasFix() && !anyway){
      new AlertDialog.Builder(this).setTitle("No GPS fix yet").setMessage("Your route and speed will be missing until GPS connects.")
        .setPositiveButton("Record anyway",new DialogInterface.OnClickListener(){ public void onClick(DialogInterface d,int i){ anyway=true; record(); }})
        .setNegativeButton("Wait",null).show(); return; }
    anyway=false; if(!startSession()) return;
    retries=0; startAudio();
    say(mic.recording()?"Recording":"Logging without phone audio.");
    if(ready){ command(0);
      ui.postDelayed(new Runnable(){ public void run(){ if(ready && !recording && Telemetry.active) say("The camera hasn't started. Check it."); }},5000); }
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
      model = (p[0]&255)|((p[1]&255)<<8); if(model==0) model=(p[2]&255)|((p[3]&255)<<8);
      history.add("Camera model code "+Integer.toHexString(model));
      byte[] a = new byte[9]; Frame.le(a,0,deviceId(),4); send(0,0x19,0x20,a,s);
      getPreferences(0).edit().putBoolean("paired_"+camera,true).apply();
      ready=true; ui.removeCallbacks(timeout); draw(); say("Connected to camera");
      ui.postDelayed(new Runnable(){ public void run(){ send(0x1D,0x05,0,new byte[]{3,20,0,0,0,0},seq++); }},400);
    } else if(set==0x1D && cmd==0x02 && p.length>=38){
      if((p[1]&255)!=lastState){ lastState=p[1]&255; history.add("Camera mode "+(p[0]&255)+", state "+lastState); }
      boolean now = p[1]==3;
      if(now!=recording){ recording=now; note(now?"Camera started recording":"Camera stopped recording"); if(now){ if(Telemetry.active || (visible && startSession())) startAudio(); else if(!visible) note("Camera started while the app was hidden; phone not recording"); } else stopSession(); draw(); }
      camText.setText((model==0xFF33?"Osmo Action 4":model==0xFF44?"Osmo Action 5 Pro":model==0xFF55?"Osmo Action 6":"DJI camera")+(recording?" recording":" ready")+", battery "+(p[37]&255)+"%");
    } else if(set==0x1D && cmd==0x03 && p.length>0) note("Camera reply to record command: "+(p[0]&255));
  }
}
