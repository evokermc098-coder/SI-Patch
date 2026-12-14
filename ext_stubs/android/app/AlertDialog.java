package android.app;
import android.content.*;
public class AlertDialog {
    public static class Builder {
        public Builder(Context c){}
        public Builder setTitle(CharSequence t){return this;}
        public Builder setItems(CharSequence[] items, DialogInterface.OnClickListener l){return this;}
        public Builder setNegativeButton(CharSequence t, DialogInterface.OnClickListener l){return this;}
        public AlertDialog show(){return null;}
    }
}
