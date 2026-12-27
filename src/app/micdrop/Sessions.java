package app.micdrop;

import android.app.AlertDialog; import android.content.*; import android.graphics.*; import android.view.*; import android.widget.*;
import java.io.*; import java.text.SimpleDateFormat; import java.util.*;

/** The sessions page: one card per recording, grouped by day. */
final class Sessions {
  static final class Info { File file; Date start; long seconds; double metres, top, peak; int activity; boolean audio, camera; List<double[]> points; }
  private static final Map<String,Info> cache = new HashMap<>();

  static Info read(File f){
    String key=f.getName()+f.length(); synchronized(cache){ if(cache.containsKey(key)) return cache.get(key); }
    Info s=new Info(); s.file=f; s.start=new Date(f.lastModified());
    try {
      s.start=new SimpleDateFormat("'session-'yyyyMMdd-HHmmss",Locale.US).parse(f.getName().replace(".csv",""));
      long first=0,last=0;
      try(BufferedReader in=new BufferedReader(new FileReader(f))){
        for(String line;(line=in.readLine())!=null;){
          String[] p=line.split(",");
          if(p[0].equals("M") && p.length>3){ s.activity=Integer.parseInt(p[1]); s.audio=p[2].equals("1"); s.camera=p[3].equals("1"); }
          else if((p[0].equals("G")||p[0].equals("P")) && p.length>4){ long t=Long.parseLong(p[1]); if(first==0) first=t; last=t; }
        }
      }
      s.seconds=(last-first)/1000;
      s.points=Formats.read(f,Main.LIMITS[s.activity],0);
      for(double[] p:s.points){ s.top=Math.max(s.top,p[4]*3.6); s.peak=Math.max(s.peak,p[5]); s.metres=p[10]; }
    } catch(Exception e){ s.points=new ArrayList<>(); }
    synchronized(cache){ cache.put(key,s); }
    return s;
  }

  static void show(final Main m,final LinearLayout page){
    page.removeAllViews(); page.addView(m.label("Sessions"));
    final File[] files=Telemetry.folder(m).listFiles();
    if(files==null || files.length==0){ page.addView(m.text("Your recordings will appear here.",13,Main.GREY)); return; }
    Arrays.sort(files,Collections.reverseOrder());
    final TextView loading=m.text("Loading…",13,Main.GREY); page.addView(loading);
    new Thread(){ public void run(){
      final List<Info> all=new ArrayList<>();
      for(File f:files) if(!(Telemetry.active && f==files[0])) all.add(read(f));
      m.runOnUiThread(new Runnable(){ public void run(){
        page.removeAllViews(); page.addView(m.label("Sessions")); String day="";
        for(Info s:all){
          String d=new SimpleDateFormat("EEEE d MMMM yyyy",Locale.getDefault()).format(s.start);
          if(!d.equals(day)){ day=d; page.addView(m.text(d,12,Main.MINT)); }
          card(m,page,s);
        }
      }});
    }}.start();
  }

  static String title(Main m,Info s){
    return m.getSharedPreferences("names",0).getString(s.file.getName(), new SimpleDateFormat("EEE d MMM, h:mm a",Locale.getDefault()).format(s.start));
  }
  static String summary(Info s){
    String time=String.format(Locale.US,"%d:%02d",s.seconds/60,s.seconds%60);
    String kind=Main.ACTIVITIES[s.activity].split(" \\(")[0];
    return kind+", "+time+(s.points.isEmpty()?"\nNo GPS recorded":String.format(Locale.US,"\n%.2f km, top %.0f km/h",s.metres/1000,s.top))
      +(s.audio?"\nAudio":"")+(s.camera?(s.audio?" and camera":"\nCamera"):"");
  }
  private static void card(final Main m,final LinearLayout page,final Info s){
    LinearLayout c=m.card(page); c.setOrientation(0); c.setGravity(Gravity.CENTER_VERTICAL);
    LinearLayout words=m.column(); words.addView(m.label(title(m,s))); words.addView(m.text(summary(s),13,Main.GREY));
    c.addView(words,new LinearLayout.LayoutParams(0,-2,1));
    if(s.points.size()>1) c.addView(new Route(m,s.points),m.dp(72),m.dp(72));
    c.setOnClickListener(new View.OnClickListener(){ public void onClick(View v){ open(m,page,s); }});
  }
  private static void open(final Main m,final LinearLayout page,final Info s){
    TextView head=m.text(title(m,s)+"\n"+summary(s)+(s.points.isEmpty()?"":String.format(Locale.US,"\nPeak %.2f g, %d GPS points",s.peak,s.points.size())),15,Main.WHITE);
    head.setPadding(m.dp(24),m.dp(16),m.dp(24),m.dp(8));
    new AlertDialog.Builder(m,android.R.style.Theme_Material_Dialog_Alert).setCustomTitle(head)
      .setItems(new String[]{"Export GPX","Export VBO","Export FIT","Rename","Delete"},new DialogInterface.OnClickListener(){ public void onClick(DialogInterface d,int i){
        if(i<3) m.export(s.file,new String[]{"gpx","vbo","fit"}[i],Main.LIMITS[s.activity]);
        else if(i==3){
          final EditText name=new EditText(m); name.setText(title(m,s));
          new AlertDialog.Builder(m).setTitle("Rename session").setView(name).setNegativeButton("Cancel",null).setPositiveButton("Save",new DialogInterface.OnClickListener(){ public void onClick(DialogInterface x,int y){
            String n=name.getText().toString().trim(); SharedPreferences.Editor e=m.getSharedPreferences("names",0).edit();
            if(n.isEmpty()) e.remove(s.file.getName()); else e.putString(s.file.getName(),n); e.apply(); show(m,page); }}).show();
        } else new AlertDialog.Builder(m).setMessage("Delete this session?").setNegativeButton("Cancel",null)
          .setPositiveButton("Delete",new DialogInterface.OnClickListener(){ public void onClick(DialogInterface x,int y){ s.file.delete(); show(m,page); }}).show();
      }}).show();
  }
  /** A small drawing of the route's shape. */
  private static final class Route extends View {
    private final List<double[]> pts; private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    Route(Context c,List<double[]> p){ super(c); pts=p; paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(4); paint.setColor(Main.MINT); }
    protected void onDraw(Canvas canvas){
      double a=90,b=-90,c=180,d=-180; for(double[] p:pts){ a=Math.min(a,p[1]); b=Math.max(b,p[1]); c=Math.min(c,p[2]); d=Math.max(d,p[2]); }
      double k=Math.cos(Math.toRadians(a)), w=(d-c)*k, h=b-a, scale=(getWidth()-12)/Math.max(1e-6,Math.max(w,h));
      Path path=new Path(); int step=Math.max(1,pts.size()/300);
      for(int i=0;i<pts.size();i+=step){
        float x=(float)((getWidth()-w*scale)/2+(pts.get(i)[2]-c)*k*scale), y=(float)((getHeight()+h*scale)/2-(pts.get(i)[1]-a)*scale);
        if(i==0) path.moveTo(x,y); else path.lineTo(x,y);
      }
      canvas.drawPath(path,paint);
    }
  }
}
