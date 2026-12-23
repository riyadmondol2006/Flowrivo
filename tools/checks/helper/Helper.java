package com.riyadm.flowcheck;

import android.app.*;
import android.content.*;
import android.media.*;
import android.media.session.*;
import android.os.*;
import android.view.*;
import android.widget.*;

/** A stand-in for "some other app": posts notifications, plays media, shows buttons, and is a plugin that follows the Locale convention. */
public class Helper {
    static MediaSession session;
    static final String F = "com.riyadm.Flowrivo";

    static PendingIntent ring(Context c) { return PendingIntent.getActivity(c, 7, new Intent(c, Main.class), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT); }
    static String order(Context c, Intent i) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        String what = String.valueOf(i.getStringExtra("do")), a = i.getStringExtra("a"), b = i.getStringExtra("b");
        switch (what) {
            case "note": {
                nm.createNotificationChannel(new NotificationChannel("c2", "Checks", NotificationManager.IMPORTANCE_DEFAULT));
                Notification.Builder n = new Notification.Builder(c, "c2").setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle(a).setContentText(b).setAutoCancel(true)
                    .setContentIntent(PendingIntent.getActivity(c, 0, new Intent(c, Main.class), PendingIntent.FLAG_IMMUTABLE))
                    .addAction(new Notification.Action.Builder(null, "Archive", PendingIntent.getActivity(c, 0, new Intent(c, Main.class), PendingIntent.FLAG_IMMUTABLE)).build());
                if (i.getStringExtra("cat") != null) n.setCategory(i.getStringExtra("cat"));
                nm.notify(a.hashCode(), n.build()); return "posted";
            }
            case "unnote": nm.cancel(a.hashCode()); return "cancelled";
            case "play": case "pause": {
                if (session == null) { session = new MediaSession(c.getApplicationContext(), "check"); session.setActive(true); }
                if (a != null) session.setMetadata(new MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, a).putString(MediaMetadata.METADATA_KEY_ARTIST, b).putString(MediaMetadata.METADATA_KEY_ALBUM, "Album").putLong(MediaMetadata.METADATA_KEY_DURATION, 61000).build());
                session.setPlaybackState(new PlaybackState.Builder().setState(what.equals("play") ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED, 0, 1f).setActions(PlaybackState.ACTION_PLAY_PAUSE).build()); return what;
            }
            // What a music player does when it starts: from then on Android sends it the headset buttons.
            case "sound": {
                if (session == null) { session = new MediaSession(c.getApplicationContext(), "check"); session.setActive(true); }
                AudioTrack t = new AudioTrack.Builder().setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                    .setAudioFormat(new AudioFormat.Builder().setSampleRate(44100).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()).setBufferSizeInBytes(88200 * 3).setTransferMode(AudioTrack.MODE_STATIC).build();
                t.write(new short[44100 * 3], 0, 44100 * 3); t.play(); new Handler(Looper.getMainLooper()).postDelayed(t::release, 3000); return "playing";
            }
            case "stop": if (session != null) session.release(); session = null; return "stopped";
            case "state": c.getSharedPreferences("p", 0).edit().putInt("state", Integer.parseInt(a)).putString("v", b).commit();
                c.sendBroadcast(new Intent("com.twofortyfouram.locale.intent.action.REQUEST_QUERY").putExtra("com.twofortyfouram.locale.intent.extra.ACTIVITY", "event".equals(i.getStringExtra("who")) ? EditEvent.class.getName() : Edit.class.getName())); return "asked";
            case "send": c.sendBroadcast(new Intent("com.riyadm.flowrivo." + a).setComponent(new ComponentName(F, "com.riyadm.flowrivo.system.ExternalReceiver")).putExtra("task", b).putExtra("command", b).putExtra("id", b).putExtra("room", "attic")); return "sent";
            case "run": try { c.startActivity(new Intent().setComponent(new ComponentName(F, "com.riyadm.flowrivo.system.RunActivity")).putExtra("task", b).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return "started"; } catch (Exception e) { return e.toString(); }
            case "alarm": c.getSystemService(AlarmManager.class).setAlarmClock(new AlarmManager.AlarmClockInfo(System.currentTimeMillis() + Long.parseLong(a) * 1000, ring(c)), ring(c)); return "set";
            case "noalarm": c.getSystemService(AlarmManager.class).cancel(ring(c)); return "cleared";
            case "clip": c.getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("x", a)); return "copied";
            case "fired": return c.getSharedPreferences("p", 0).getString("fired", "");
        }
        return "unknown " + what;
    }

    static final String BUNDLE = "com.twofortyfouram.locale.intent.extra.BUNDLE", BLURB = "com.twofortyfouram.locale.intent.extra.BLURB", VARS = "net.dinglisch.android.tasker.extras.VARIABLES";

    /** A page with a button and, when asked, a dialog. */
    public static class Main extends Activity {
        @Override protected void onCreate(Bundle b) {
            super.onCreate(b); LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); l.setGravity(Gravity.CENTER);
            Button k = new Button(this); k.setText("Press here"); k.setOnClickListener(v -> {}); k.setOnLongClickListener(v -> true); l.addView(k);
            EditText e = new EditText(this); e.setHint("Type here"); l.addView(e); setContentView(l); go(getIntent());
        }
        @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); go(i); }
        private void go(Intent i) { if ("dialog".equals(i.getStringExtra("do"))) new AlertDialog.Builder(this).setTitle(i.getStringExtra("a")).setMessage("A dialog").setPositiveButton("OK", null).show(); else if (i.getStringExtra("do") != null) order(this, i); }
    }
    public static class Orders extends BroadcastReceiver { @Override public void onReceive(Context c, Intent i) { setResultData(order(c, i)); } }
    static void edited(Activity a) { Bundle b = new Bundle(); b.putString("say", "hello"); a.setResult(Activity.RESULT_OK, new Intent().putExtra(BUNDLE, b).putExtra(BLURB, "Check")); a.finish(); }
    public static class Edit extends Activity { @Override protected void onCreate(Bundle b) { super.onCreate(b); edited(this); } }
    public static class EditEvent extends Activity { @Override protected void onCreate(Bundle b) { super.onCreate(b); edited(this); } }
    public static class Query extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent i) {
            SharedPreferences p = c.getSharedPreferences("p", 0); Bundle v = new Bundle(); v.putString("%plugvar", p.getString("v", "")); v.putString("%say", i.getBundleExtra(BUNDLE).getString("say"));
            getResultExtras(true).putBundle(VARS, v); setResultCode(p.getInt("state", 17));
        }
    }
    public static class Fire extends BroadcastReceiver { @Override public void onReceive(Context c, Intent i) { c.getSharedPreferences("p", 0).edit().putString("fired", i.getBundleExtra(BUNDLE).getString("say")).commit(); } }
}
