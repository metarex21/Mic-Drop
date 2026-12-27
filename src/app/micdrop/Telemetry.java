package app.micdrop;

import android.app.*; import android.content.*; import android.hardware.*; import android.location.*; import android.net.Uri;
import android.os.*; import android.provider.MediaStore;
import java.io.*; import java.text.SimpleDateFormat; import java.util.*;

/** Foreground service that logs GPS and motion, so a session survives the screen turning off. */
public class Telemetry extends Service implements LocationListener, SensorEventListener {
  static volatile boolean active; static volatile long since; static volatile double speed, peakG; static volatile boolean hadAudio, hadCamera; private int activity;
  private PrintWriter out; private PowerManager.WakeLock wake; private long lastMotion; private double fixPeak; private final double[] sum=new double[3]; private int count;

  static File folder(Context c){ File f=new File(c.getFilesDir(),"sessions"); f.mkdirs(); return f; }
  public IBinder onBind(Intent i){ return null; }

  public int onStartCommand(Intent i,int flags,int id){
    if(active) return START_NOT_STICKY;
    try {
      NotificationManager nm=getSystemService(NotificationManager.class);
      nm.createNotificationChannel(new NotificationChannel("rec","Recording",NotificationManager.IMPORTANCE_LOW));
      PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,Main.class),PendingIntent.FLAG_IMMUTABLE);
      Notification note=new Notification.Builder(this,"rec").setContentTitle("Mic Drop is logging").setContentText("GPS and motion")
        .setSmallIcon(android.R.drawable.ic_menu_mylocation).setContentIntent(open).build();
      startForeground(1,note,8);
      try { if(type(i)!=8) startForeground(1,note,type(i)); } catch(Exception e){ new AppLog(this).add("Locked-screen audio unavailable: "+e); }
      out=new PrintWriter(new File(folder(this),"session-"+new SimpleDateFormat("yyyyMMdd-HHmmss",Locale.US).format(new Date())+".csv"));
      getSystemService(LocationManager.class).requestLocationUpdates(LocationManager.GPS_PROVIDER,0,0,this);
      SensorManager sm=getSystemService(SensorManager.class);
      sm.registerListener(this,sm.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION),40000);
      wake=getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"micdrop:log"); wake.acquire(6*3600000L);
      String cal=getSharedPreferences("sound",0).getString("cal",null); if(cal!=null && i!=null && i.getBooleanExtra("vehicle",true)) out.println("C,"+cal);
      activity=getSharedPreferences("sound",0).getInt("activity",0); meta();
      active=true; since=SystemClock.elapsedRealtime(); speed=0; peakG=0;
    } catch(Exception e){ new AppLog(this).add("Telemetry failed: "+e); stopSelf(); }
    return START_NOT_STICKY;
  }
  private int type(Intent i){ return i!=null && i.getBooleanExtra("mic",false) ? 8|128 /* location, microphone */ : 8; }
  private void meta(){ out.println("M,"+activity+","+(hadAudio?1:0)+","+(hadCamera?1:0)); out.flush(); }
  public void onLocationChanged(Location l){
    speed=l.getSpeed()*3.6;
    int n=Math.max(1,count);
    out.printf(Locale.US,"P,%d,%.7f,%.7f,%.1f,%.2f,%.1f,%.2f,%.1f,%.3f,%.3f,%.3f,%d%n",l.getTime(),l.getLatitude(),l.getLongitude(),l.getAltitude(),l.getSpeed(),l.getAccuracy(),fixPeak,
      l.hasBearing()?l.getBearing():-1f,sum[0]/n,sum[1]/n,sum[2]/n,l.getExtras()==null?0:l.getExtras().getInt("satellites",0));
    count=0; sum[0]=sum[1]=sum[2]=0; fixPeak=0; out.flush();
  }
  public void onSensorChanged(SensorEvent e){
    float x=e.values[0],y=e.values[1],z=e.values[2]; double g=Math.sqrt(x*x+y*y+z*z)/9.80665;
    sum[0]+=x; sum[1]+=y; sum[2]+=z; count++; fixPeak=Math.max(fixPeak,g); peakG=Math.max(peakG,g);
    long now=System.currentTimeMillis(); if(now-lastMotion<40) return; lastMotion=now;
    out.printf(Locale.US,"G,%d,%.2f,%.2f,%.2f%n",now,x,y,z);
  }
  public void onAccuracyChanged(Sensor s,int a){}
  public void onProviderEnabled(String p){}
  public void onProviderDisabled(String p){}
  public void onStatusChanged(String p,int s,Bundle b){}
  public void onDestroy(){
    if(active){
      getSystemService(LocationManager.class).removeUpdates(this); getSystemService(SensorManager.class).unregisterListener(this);
      meta(); out.close(); if(wake.isHeld()) wake.release(); active=false;
    }
  }


}
