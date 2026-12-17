package android.content;
import android.content.pm.PackageManager;
import android.os.Looper;
import java.io.File;
public class Context {
    public static final int CONTEXT_INCLUDE_CODE = 1;
    public static final int CONTEXT_IGNORE_SECURITY = 2;
    public String getPackageName(){return null;}
    public ContentResolver getContentResolver(){return null;}
    public PackageManager getPackageManager(){return null;}
    public File getFilesDir(){return null;}
    public File getCacheDir(){return null;}
    public void startActivity(Intent i){}
    public Looper getMainLooper(){return null;}
    public boolean bindService(Intent i, ServiceConnection c, int f){return false;}
    public void unbindService(ServiceConnection c){}
    public Context createPackageContext(String p, int f) {return null;}
    public Context getApplicationContext(){return null;}
    public ClassLoader getClassLoader(){return null;}
}
