package app.micdrop;

import android.content.*; import android.media.*; import android.net.Uri; import android.os.*; import android.provider.MediaStore;
import java.io.*; import java.nio.*; import java.nio.channels.FileChannel; import java.text.SimpleDateFormat; import java.util.*;

/** Watches the external mic for the level meter and writes takes to Music/Mic Drop as WAV. */
final class Recorder {
  interface Listener { void level(int percent); void failed(String why); }
  private final Context context; private final Listener listener; private final AudioManager am;
  private final Handler ui = new Handler(Looper.getMainLooper());
  private volatile boolean running; private Thread thread; private AudioDeviceInfo device; private int rate;
  private final Object lock = new Object();
  private ParcelFileDescriptor file; private FileChannel out; private long bytes; String name;

  Recorder(Context c, Listener l){ context=c; listener=l; am=(AudioManager)c.getSystemService(Context.AUDIO_SERVICE); }

  static boolean usb(AudioDeviceInfo d){ return d.getType()==AudioDeviceInfo.TYPE_USB_DEVICE || d.getType()==AudioDeviceInfo.TYPE_USB_HEADSET; }
  static boolean bt(AudioDeviceInfo d){ return d.getType()==AudioDeviceInfo.TYPE_BLUETOOTH_SCO || d.getType()==26; }

  /** USB receiver first, then Bluetooth. Never the built-in mic. */
  AudioDeviceInfo find(){
    AudioDeviceInfo found=null;
    for(AudioDeviceInfo d: am.getDevices(AudioManager.GET_DEVICES_INPUTS)){
      if(usb(d)) return d;
      if(bt(d) && found==null) found=d;
    }
    return found;
  }
  String describe(){ return device==null?null:(usb(device)?"USB receiver: ":"Bluetooth: ")+device.getProductName()+", "+rate/1000+" kHz"; }
  boolean ready(){ return running; }
  boolean onUsb(){ return device!=null && usb(device); }
  /** True while the mic in use is still connected. */
  boolean present(){
    AudioDeviceInfo current=device; if(current==null) return false;
    for(AudioDeviceInfo d: am.getDevices(AudioManager.GET_DEVICES_INPUTS)) if(d.getId()==current.getId()) return true;
    return false;
  }
  boolean recording(){ synchronized(lock){ return out!=null; } }

  void start(){
    stop(); device=find(); if(device==null) return;
    rate = usb(device)?48000:16000;
    if(bt(device)) route(true);
    final AudioRecord r;
    try {
      int size = Math.max(AudioRecord.getMinBufferSize(rate,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT), rate);
      r = new AudioRecord(usb(device)?MediaRecorder.AudioSource.MIC:MediaRecorder.AudioSource.VOICE_COMMUNICATION,
          rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size*2);
      r.setPreferredDevice(device); r.startRecording();
    } catch(Exception e){ listener.failed("Couldn't open the mic. "+e.getMessage()); return; }
    running=true;
    thread = new Thread(){ public void run(){
      byte[] buf = new byte[rate/10*2]; int count=0, wrong=0;
      while(running){
        int n = r.read(buf,0,buf.length);
        if(n<=0){ fail("The mic stopped sending audio."); break; }
        AudioDeviceInfo now = r.getRoutedDevice();
        if(now!=null && !(usb(device)?usb(now):bt(now))){ if(++wrong>15){ fail("The phone switched to another mic."); break; } continue; }
        wrong=0;
        int peak=0; for(int i=0;i+1<n;i+=2) peak=Math.max(peak,Math.abs((short)((buf[i]&255)|(buf[i+1]<<8))));
        final int percent = peak==0?0:(int)Math.max(0,100+20*Math.log10(peak/32768.0)*100/60);
        ui.post(new Runnable(){ public void run(){ listener.level(percent); }});
        synchronized(lock){ if(out!=null) try {
          ByteBuffer data=ByteBuffer.wrap(buf,0,n); while(data.hasRemaining()) out.write(data);
          bytes+=n; if(++count%10==0) header();
        } catch(IOException e){ fail("Couldn't write the audio file."); break; } }
      }
      try { r.stop(); } catch(Exception ignored){}
      r.release();
    }};
    thread.start();
  }
  private void fail(final String why){ running=false; ui.post(new Runnable(){ public void run(){ listener.failed(why); }}); }
  void stop(){
    endTake(); running=false;
    if(thread!=null){ try { thread.join(500); } catch(InterruptedException ignored){} thread=null; route(false); }
    device=null;
  }
  private void route(boolean on){
    if(Build.VERSION.SDK_INT>=31){
      if(!on){ am.clearCommunicationDevice(); return; }
      for(AudioDeviceInfo d: am.getAvailableCommunicationDevices()) if(bt(d)){ am.setCommunicationDevice(d); return; }
    } else if(on){ am.startBluetoothSco(); am.setBluetoothScoOn(true); }
    else { am.setBluetoothScoOn(false); am.stopBluetoothSco(); }
  }

  boolean beginTake(){
    if(!running) return false;
    synchronized(lock){
      if(out!=null) return true;
      SharedPreferences p = context.getSharedPreferences("takes",0); int take=p.getInt("n",0)+1;
      name = "DJI_"+new SimpleDateFormat("yyyyMMddHHmmss",Locale.US).format(new Date())+"_MicDrop_T"+String.format(Locale.US,"%02d",take)+".wav";
      ContentValues v = new ContentValues();
      v.put(MediaStore.MediaColumns.DISPLAY_NAME,name); v.put(MediaStore.MediaColumns.MIME_TYPE,"audio/x-wav");
      v.put(MediaStore.MediaColumns.RELATIVE_PATH,"Music/Mic Drop");
      try {
        Uri uri = context.getContentResolver().insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,v);
        file = context.getContentResolver().openFileDescriptor(uri,"rw");
        out = new FileOutputStream(file.getFileDescriptor()).getChannel(); bytes=0; header(); out.position(44);
      } catch(Exception e){ out=null; return false; }
      p.edit().putInt("n",take).apply(); return true;
    }
  }
  void endTake(){
    synchronized(lock){
      if(out==null) return;
      try { header(); out.close(); file.close(); } catch(IOException ignored){}
      out=null;
    }
  }
  /** Rewritten about once a second, so an interrupted take still opens. */
  private void header() throws IOException {
    ByteBuffer h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
    h.put("RIFF".getBytes()).putInt((int)(36+bytes)).put("WAVEfmt ".getBytes()).putInt(16)
     .putShort((short)1).putShort((short)1).putInt(rate).putInt(rate*2).putShort((short)2).putShort((short)16)
     .put("data".getBytes()).putInt((int)bytes).flip();
    out.write(h,0);
  }
}
