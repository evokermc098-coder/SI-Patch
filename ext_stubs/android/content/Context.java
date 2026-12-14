package android.content;
import android.os.Looper;
import java.io.File;
public class Context {
    public String getPackageName(){return null;}
    public ContentResolver getContentResolver(){return null;}
    public File getCacheDir(){return null;}
    public void startActivity(Intent i){}
    public Looper getMainLooper(){return null;}
}
