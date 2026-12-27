package app.micdrop;

import java.io.*; import java.text.SimpleDateFormat; import java.util.*;

/** Turns a session log into GPX, VBO or FIT. Plain Java, so it can be tested on a PC. */
final class Formats {
  // point: 0 time ms, 1 lat, 2 lon, 3 height, 4 speed m/s, 5 peak g, 6 heading, 7 forward g, 8 right g, 9 satellites, 10 metres
  static List<double[]> read(File f,double maxKmh,long offsetMs) throws IOException {
    List<double[]> list=new ArrayList<>(); double[] cal=null, last=null; int jumps=0; double metres=0;
    try(BufferedReader in=new BufferedReader(new FileReader(f))){
      for(String line;(line=in.readLine())!=null;){
        String[] s=line.split(",");
        if(s[0].equals("C") && s.length==7){ cal=new double[6]; for(int i=0;i<6;i++) cal[i]=Double.parseDouble(s[i+1]); }
        if(!s[0].equals("P") || s.length<8) continue;
        double[] p=new double[11]; p[0]=Long.parseLong(s[1])+offsetMs;
        for(int i=1;i<=5;i++) p[i]=Double.parseDouble(s[i==5?7:i+1]);
        if(Double.parseDouble(s[6])>30 || p[4]*3.6>maxKmh) continue;
        p[6]=s.length>8?Double.parseDouble(s[8]):-1;
        if(s.length>12){ p[9]=Double.parseDouble(s[12]);
          if(cal!=null) for(int i=0;i<3;i++){ double a=Double.parseDouble(s[9+i])/9.80665; p[7]+=a*cal[i]; p[8]+=a*cal[i+3]; } }
        if(last!=null){
          double r=Math.PI/180, dy=(p[1]-last[1])*r, dx=(p[2]-last[2])*r*Math.cos(p[1]*r), d=Math.hypot(dx,dy)*6371000;
          if(d/Math.max(0.1,(p[0]-last[0])/1000)*3.6>maxKmh && ++jumps<4) continue;
          if(jumps<4) metres+=d;
          if(p[6]<0) p[6]=(Math.toDegrees(Math.atan2(dx,dy))+360)%360;
        }
        if(p[6]<0) p[6]=0;
        jumps=0; p[10]=metres; list.add(p); last=p;
      }
    }
    return list;
  }
  static SimpleDateFormat utc(String pattern){ SimpleDateFormat f=new SimpleDateFormat(pattern,Locale.US); f.setTimeZone(TimeZone.getTimeZone("UTC")); return f; }

  static byte[] gpx(List<double[]> pts) throws IOException {
    SimpleDateFormat iso=utc("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'");
    StringBuilder x=new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<gpx version=\"1.1\" creator=\"Mic Drop\" xmlns=\"http://www.topografix.com/GPX/1/1\"><trk><trkseg>\n");
    for(double[] p:pts) x.append(String.format(Locale.US,"<trkpt lat=\"%.7f\" lon=\"%.7f\"><ele>%.1f</ele><time>%s</time><extensions><speed>%.2f</speed><gforce>%.2f</gforce></extensions></trkpt>\n",
        p[1],p[2],p[3],iso.format(new Date((long)p[0])),p[4],p[5]));
    return x.append("</trkseg></trk></gpx>\n").toString().getBytes("UTF-8");
  }

  static byte[] vbo(List<double[]> pts) throws IOException {
    StringBuilder x=new StringBuilder("File created on "+utc("dd/MM/yyyy 'at' HH:mm:ss").format(new Date((long)pts.get(0)[0]))
      +"\r\n\r\n[header]\r\nsatellites\r\ntime\r\nlatitude\r\nlongitude\r\nvelocity kmh\r\nheading\r\nheight\r\nLongacc\r\nLatacc\r\nTotalG\r\n\r\n[channel units]\r\ng\r\ng\r\ng\r\n\r\n[column names]\r\nsats time lat long velocity heading height Longacc Latacc TotalG\r\n\r\n[data]\r\n");
    SimpleDateFormat t=utc("HHmmss.SSS");
    for(double[] p:pts) x.append(String.format(Locale.US,"%03d %s %+012.5f %+012.5f %07.3f %06.2f %+09.2f %+.3f %+.3f %.3f\r\n",
        (int)p[9],t.format(new Date((long)p[0])),p[1]*60,-p[2]*60,p[4]*3.6,p[6],p[3],p[7],p[8],p[5]));
    return x.toString().getBytes("UTF-8");
  }

  private static void le(OutputStream o,long v,int n) throws IOException { for(int i=0;i<n;i++) o.write((int)(v>>>(8*i))&255); }
  /** def holds field number, size and base type for each field. */
  private static void define(OutputStream o,int local,int global,int[] def,boolean developer) throws IOException {
    o.write(0x40|(developer?0x20:0)|local); o.write(0); o.write(0); le(o,global,2); o.write(def.length/3); for(int d:def) o.write(d);
    if(developer){ o.write(1); o.write(0); o.write(4); o.write(0); }
  }
  static byte[] fit(List<double[]> pts) throws IOException {
    ByteArrayOutputStream o=new ByteArrayOutputStream();
    long epoch=631065600L, start=(long)pts.get(0)[0]/1000-epoch, end=(long)pts.get(pts.size()-1)[0]/1000-epoch, ms=(end-start)*1000;
    long cm=Math.round(pts.get(pts.size()-1)[10]*100);
    define(o,0,0,new int[]{0,1,0, 1,2,0x84, 2,2,0x84, 4,4,0x86},false); o.write(0); o.write(4); le(o,255,2); le(o,0,2); le(o,start,4);
    define(o,1,207,new int[]{3,1,2},false); o.write(1); o.write(0);
    define(o,2,206,new int[]{0,1,2, 1,1,2, 2,1,2, 3,8,7, 8,2,7},false); o.write(2); o.write(0); o.write(0); o.write(0x88); o.write("g_force\0".getBytes()); o.write("g\0".getBytes());
    define(o,3,20,new int[]{253,4,0x86, 0,4,0x85, 1,4,0x85, 2,2,0x84, 5,4,0x86, 6,2,0x84},true);
    for(double[] p:pts){ o.write(3); le(o,(long)p[0]/1000-epoch,4); le(o,Math.round(p[1]*2147483648.0/180),4); le(o,Math.round(p[2]*2147483648.0/180),4);
      le(o,Math.round((p[3]+500)*5),2); le(o,Math.round(p[10]*100),4); le(o,Math.round(p[4]*1000),2); le(o,Float.floatToIntBits((float)p[5]),4); }
    int[] lap={253,4,0x86, 2,4,0x86, 7,4,0x86, 8,4,0x86, 9,4,0x86};
    for(int global:new int[]{19,18}){ define(o,4,global,lap,false); o.write(4); le(o,end,4); le(o,start,4); le(o,ms,4); le(o,ms,4); le(o,cm,4); }
    define(o,5,34,new int[]{253,4,0x86, 0,4,0x86, 1,2,0x84, 2,1,0},false); o.write(5); le(o,end,4); le(o,ms,4); le(o,1,2); o.write(0);
    byte[] data=o.toByteArray(); ByteArrayOutputStream file=new ByteArrayOutputStream();
    file.write(14); file.write(0x20); le(file,2132,2); le(file,data.length,4); file.write(".FIT".getBytes()); le(file,0,2); file.write(data);
    int crc=0; for(byte b:file.toByteArray()){ crc^=b&255; for(int i=0;i<8;i++) crc=(crc&1)!=0?(crc>>>1)^0xA001:crc>>>1; }
    le(file,crc,2); return file.toByteArray();
  }
}
