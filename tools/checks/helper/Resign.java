import android.content.ComponentName;

/** Gives up Flowrivo's device admin role, run as Flowrivo itself. Android won't uninstall an app that holds it, and adb may not take it away. */
public class Resign {
    public static void main(String[] a) throws Exception {
        Object b = Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, "device_policy");
        Object p = Class.forName("android.app.admin.IDevicePolicyManager$Stub").getMethod("asInterface", android.os.IBinder.class).invoke(null, b);
        p.getClass().getMethod("removeActiveAdmin", ComponentName.class, int.class).invoke(p, new ComponentName("com.riyadm.Flowrivo", "com.riyadm.flowrivo.system.AdminReceiver"), 0);
        System.out.println("resigned");
    }
}
