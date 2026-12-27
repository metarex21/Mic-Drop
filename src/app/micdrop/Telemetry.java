package app.micdrop;

import android.app.*; import android.content.*; import android.hardware.*; import android.location.*; import android.net.Uri;
import android.os.*; import android.provider.MediaStore;
import java.io.*; import java.text.SimpleDateFormat; import java.util.*;

/** Foreground service that logs GPS and motion, so a session survives the screen turning off. */
public class Telemetry extends Service implements LocationListener, SensorEventListener {
  static volatile boolean active; static volatile long since; static volatile double speed, peakG;
  private PrintWriter out; private PowerManager.WakeLock wake; private long lastMotion; private double fixPeak;

  static File folder(Context c){ File f=new File(c.getFilesDir(),"sessions"); f.mkdirs(); return f; }
  public IBinder onBind(Intent i){ return null; }

  public int onStartCommand(Intent i,int flags,int id){
    if(active) return START_NOT_STICKY;
    try {
      NotificationManager nm=getSystemService(NotificationManager.class);
      nm.createNotificationChannel(new NotificationChannel("rec","Recording",NotificationManager.IMPORTANCE_LOW));
      PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,Main.class),PendingIntent.FLAG_IMMUTABLE);
      startForeground(1,new Notification.Builder(this,"rec").setContentTitle("Mic Drop is logging").setContentText("GPS and motion")
        .setSmallIcon(android.R.drawable.ic_menu_mylocation).setContentIntent(open).build(), 8 /* location */);
      out=new PrintWriter(new File(folder(this),"session-"+new SimpleDateFormat("yyyyMMdd-HHmmss",Locale.US).format(new Date())+".csv"));
      getSystemService(LocationManager.class).requestLocationUpdates(LocationManager.GPS_PROVIDER,0,0,this);
      SensorManager sm=getSystemService(SensorManager.class);
      sm.registerListener(this,sm.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION),40000);
      wake=getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"micdrop:log"); wake.acquire(6*3600000L);
      active=true; since=SystemClock.elapsedRealtime(); speed=0; peakG=0;
    } catch(Exception e){ new AppLog(this).add("Telemetry failed: "+e); stopSelf(); }
    return START_NOT_STICKY;
  }
  public void onLocationChanged(Location l){
    speed=l.getSpeed()*3.6;
    out.printf(Locale.US,"P,%d,%.7f,%.7f,%.1f,%.2f,%.1f,%.2f%n",l.getTime(),l.getLatitude(),l.getLongitude(),l.getAltitude(),l.getSpeed(),l.getAccuracy(),fixPeak);
    fixPeak=0; out.flush();
  }
  public void onSensorChanged(SensorEvent e){
    float x=e.values[0],y=e.values[1],z=e.values[2]; double g=Math.sqrt(x*x+y*y+z*z)/9.80665;
    fixPeak=Math.max(fixPeak,g); peakG=Math.max(peakG,g);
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
      out.close(); if(wake.isHeld()) wake.release(); active=false;
    }
  }

  /** Writes a GPX to Downloads, leaving out poor fixes and impossible jumps. Returns a summary. */
  static String exportGpx(Context c,File session,double maxKmh) throws IOException {
    SimpleDateFormat iso=new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",Locale.US); iso.setTimeZone(TimeZone.getTimeZone("UTC"));
    StringBuilder x=new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<gpx version=\"1.1\" creator=\"Mic Drop\" xmlns=\"http://www.topografix.com/GPX/1/1\"><trk><trkseg>\n");
    Location last=null; int kept=0, dropped=0, jumps=0; double metres=0, top=0;
    try(BufferedReader in=new BufferedReader(new FileReader(session))){
      for(String line; (line=in.readLine())!=null; ){
        String[] f=line.split(","); if(!f[0].equals("P") || f.length<8) continue;
        Location l=new Location("gps"); l.setTime(Long.parseLong(f[1])); l.setLatitude(Double.parseDouble(f[2])); l.setLongitude(Double.parseDouble(f[3]));
        double v=Double.parseDouble(f[5]);
        if(Double.parseDouble(f[6])>30 || v*3.6>maxKmh){ dropped++; continue; }
        if(last!=null){
          double d=last.distanceTo(l), dt=Math.max(0.1,(l.getTime()-last.getTime())/1000.0);
          if(d/dt*3.6>maxKmh && ++jumps<4){ dropped++; continue; }
          if(jumps<4) metres+=d;
        }
        jumps=0; last=l; kept++; top=Math.max(top,v*3.6);
        x.append("<trkpt lat=\"").append(f[2]).append("\" lon=\"").append(f[3]).append("\"><ele>").append(f[4]).append("</ele><time>")
         .append(iso.format(new Date(l.getTime()))).append("</time><extensions><speed>").append(f[5]).append("</speed><gforce>").append(f[7]).append("</gforce></extensions></trkpt>\n");
      }
    }
    if(kept==0) return "No usable GPS points in this session.";
    x.append("</trkseg></trk></gpx>\n");
    String name=session.getName().replace(".csv",".gpx");
    ContentValues v=new ContentValues(); v.put(MediaStore.MediaColumns.DISPLAY_NAME,name); v.put(MediaStore.MediaColumns.MIME_TYPE,"application/gpx+xml");
    Uri uri=c.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,v);
    try(OutputStream o=c.getContentResolver().openOutputStream(uri)){ o.write(x.toString().getBytes("UTF-8")); }
    return String.format(Locale.US,"Saved %s to Downloads\n%.2f km, top %.0f km/h\n%d points, %d removed",name,metres/1000,top,kept,dropped);
  }
}
