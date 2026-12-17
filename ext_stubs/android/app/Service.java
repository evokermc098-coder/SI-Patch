package android.app;
import android.content.ContextWrapper;
import android.content.Intent;
import android.os.IBinder;
public abstract class Service extends ContextWrapper {
    public Service(){super(null);}
    public void onCreate(){}
    public IBinder onBind(Intent intent){return null;}
}
