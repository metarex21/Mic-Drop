package app.micdrop;

import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Keeps a timestamped log that survives app restarts, and exports it to Downloads. */
final class AppLog {
  private static final int MAX_BYTES = 200_000;
  private final Context context;
  private final File file;

  AppLog(Context context) {
    this.context = context;
    file = new File(context.getFilesDir(), "micdrop.log");
    if (file.length() > MAX_BYTES) file.delete();
  }

  static String version(Context c) {
    try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName; }
    catch (Exception e) { return "?"; }
  }

  synchronized void add(String line) {
    String time = new SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US).format(new Date());
    try (Writer w = new OutputStreamWriter(new FileOutputStream(file, true), "UTF-8")) {
      w.write(time + "  " + line + "\n");
    } catch (IOException ignored) { }
  }

  synchronized String read() {
    try (InputStream in = new FileInputStream(file)) {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      byte[] buf = new byte[8192];
      for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
      return out.toString("UTF-8");
    } catch (IOException e) { return ""; }
  }

  /** Returns the saved file name, or null if saving failed. */
  String saveToDownloads() {
    String name = "micdrop-log-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date()) + ".txt";
    ContentValues values = new ContentValues();
    values.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
    values.put(MediaStore.MediaColumns.MIME_TYPE, "text/plain");
    Uri uri = context.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
    if (uri == null) return null;
    try (OutputStream out = context.getContentResolver().openOutputStream(uri)) {
      String header = "Mic Drop " + version(context) + ", " + Build.MODEL + ", Android " + Build.VERSION.RELEASE + "\n";
      out.write((header + read()).getBytes("UTF-8"));
      return name;
    } catch (IOException e) { return null; }
  }
}
