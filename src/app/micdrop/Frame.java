package app.micdrop;
public class Frame {
  public static int crc(byte[] d,int n,int poly){ int c=0x3aa3;
    for(int i=0;i<n;i++){ c^=d[i]&255; for(int k=0;k<8;k++) c=(c&1)!=0?(c>>>1)^poly:c>>>1; } return c; }
  static void le(byte[] a,int o,int v,int n){ for(int i=0;i<n;i++) a[o+i]=(byte)(v>>>(8*i)); }
  public static byte[] build(int set,int cmd,int type,byte[] p,int seq){
    byte[] f=new byte[18+p.length]; f[0]=(byte)0xAA; le(f,1,f.length,2); f[3]=(byte)type; le(f,8,seq,2);
    le(f,10,crc(f,10,0xA001),2); f[12]=(byte)set; f[13]=(byte)cmd; System.arraycopy(p,0,f,14,p.length);
    le(f,f.length-4,crc(f,f.length-4,0xEDB88320),4); return f; }
  static boolean valid(byte[] f){ byte[] x=new byte[4]; le(x,0,crc(f,10,0xA001),2);
    if(x[0]!=f[10]||x[1]!=f[11]) return false; le(x,0,crc(f,f.length-4,0xEDB88320),4);
    for(int i=0;i<4;i++) if(x[i]!=f[f.length-4+i]) return false; return true; }
}
