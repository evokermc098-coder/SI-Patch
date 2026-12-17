package android.content;
import android.net.Uri;
public class Intent {
    public static final String ACTION_VIEW="android.intent.action.VIEW";
    public static final String ACTION_OPEN_DOCUMENT="android.intent.action.OPEN_DOCUMENT";
    public static final String CATEGORY_OPENABLE="android.intent.category.OPENABLE";
    public Intent(){}
    public Intent(String a){}
    public Intent(String a, Uri u){}
    public Intent addCategory(String c){return this;}
    public Intent setType(String t){return this;}
    public Intent setPackage(String p){return this;}
    public Intent putExtra(String k, String v){return this;}
    public Intent addFlags(int f){return this;}
    public Uri getData(){return null;}
    public ComponentName getComponent(){return null;}
}
