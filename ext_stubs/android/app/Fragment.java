package android.app;
import android.content.Intent;
import android.os.Bundle;
public class Fragment {
    public void setRetainInstance(boolean r){}
    public Activity getActivity(){return null;}
    public void onCreate(Bundle b){}
    public void startActivityForResult(Intent i, int rc){}
    public void onActivityResult(int rc, int res, Intent data){}
    public FragmentManager getFragmentManager(){return null;}
}
