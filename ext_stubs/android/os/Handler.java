package android.os;
public class Handler {
    public Handler(Looper l){}
    public void handleMessage(Message msg){}
    public boolean post(Runnable r){return false;}
    public boolean postDelayed(Runnable r, long delayMillis){return false;}
}
