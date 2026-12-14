package android.app;
import android.content.*;
public class Activity extends ContextWrapper {
    public static final int RESULT_OK=-1;
    public FragmentManager getFragmentManager(){return null;}
    public void runOnUiThread(Runnable r){}
}
