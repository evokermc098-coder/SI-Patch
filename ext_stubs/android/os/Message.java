package android.os;
public class Message {
    public int what;
    public int arg1;
    public Object obj;
    public Messenger replyTo;
    public static Message obtain(Handler h, int what, int arg1, int arg2, Object obj){return null;}
}
