/** Hands Android a text as if the network had sent it, run as the phone process. Newer emulators take "sms pdu" on their console and then drop it. */
public class Inject {
    public static void main(String[] a) throws Exception {
        byte[] pdu = new byte[a[1].length() / 2]; for (int i = 0; i < pdu.length; i++) pdu[i] = (byte) Integer.parseInt(a[1].substring(i * 2, i * 2 + 2), 16);
        Object b = Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, "isms");
        Object p = Class.forName("com.android.internal.telephony.ISms$Stub").getMethod("asInterface", android.os.IBinder.class).invoke(null, b);
        p.getClass().getMethod("injectSmsPduForSubscriber", int.class, byte[].class, String.class, android.app.PendingIntent.class).invoke(p, Integer.parseInt(a[0]), pdu, "3gpp", null);
        System.out.println("injected");
    }
}
