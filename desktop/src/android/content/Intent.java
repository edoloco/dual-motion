package android.content;

import android.net.Uri;
import android.os.Bundle;

import java.util.HashSet;

public class Intent {
    public static final String ACTION_VIEW = "android.intent.action.VIEW", ACTION_SEND = "android.intent.action.SEND",
            ACTION_OPEN_DOCUMENT = "android.intent.action.OPEN_DOCUMENT", ACTION_CREATE_DOCUMENT = "android.intent.action.CREATE_DOCUMENT",
            ACTION_GET_CONTENT = "android.intent.action.GET_CONTENT", ACTION_CHOOSER = "android.intent.action.CHOOSER",
            ACTION_MAIN = "android.intent.action.MAIN", ACTION_INSTALL_PACKAGE = "android.intent.action.INSTALL_PACKAGE",
            CATEGORY_OPENABLE = "android.intent.category.OPENABLE", CATEGORY_LAUNCHER = "android.intent.category.LAUNCHER",
            CATEGORY_HOME = "android.intent.category.HOME",
            EXTRA_TITLE = "android.intent.extra.TITLE", EXTRA_STREAM = "android.intent.extra.STREAM", EXTRA_TEXT = "android.intent.extra.TEXT",
            EXTRA_MIME_TYPES = "android.intent.extra.MIME_TYPES", EXTRA_INTENT = "android.intent.extra.INTENT",
            EXTRA_SUBJECT = "android.intent.extra.SUBJECT", EXTRA_ALLOW_MULTIPLE = "android.intent.extra.ALLOW_MULTIPLE";
    public static final int FLAG_GRANT_READ_URI_PERMISSION = 1, FLAG_GRANT_WRITE_URI_PERMISSION = 2, FLAG_ACTIVITY_NEW_TASK = 0x10000000,
            FLAG_ACTIVITY_CLEAR_TOP = 0x04000000, FLAG_ACTIVITY_SINGLE_TOP = 0x20000000, FLAG_ACTIVITY_REORDER_TO_FRONT = 0x00020000,
            FLAG_GRANT_PERSISTABLE_URI_PERMISSION = 64, FLAG_ACTIVITY_NO_ANIMATION = 0x00010000;

    private String action, type, pkg;
    private Uri data;
    private final Bundle extras = new Bundle();
    private final HashSet<String> cats = new HashSet<>();
    private int flags;
    private ComponentName component;

    public Intent() { }
    public Intent(String action) { this.action = action; }
    public Intent(String action, Uri data) { this.action = action; this.data = data; }
    public Intent(Context c, Class<?> cls) { component = new ComponentName(c, cls); }

    public static Intent createChooser(Intent target, CharSequence title) {
        Intent i = new Intent(ACTION_CHOOSER);
        i.putExtra(EXTRA_INTENT, target);
        i.putExtra(EXTRA_TITLE, title == null ? null : title.toString());
        return i;
    }

    public String getAction() { return action; }
    public Intent setAction(String a) { action = a; return this; }
    public Uri getData() { return data; }
    public Intent setData(Uri u) { data = u; return this; }
    public String getType() { return type; }
    public Intent setType(String t) { type = t; return this; }
    public Intent setDataAndType(Uri u, String t) { data = u; type = t; return this; }
    public Intent setPackage(String p) { pkg = p; return this; }
    public String getPackage() { return pkg; }
    public Intent addCategory(String c) { cats.add(c); return this; }
    public Intent addFlags(int f) { flags |= f; return this; }
    public Intent setFlags(int f) { flags = f; return this; }
    public int getFlags() { return flags; }
    public Intent setClassName(String pkg, String cls) { return this; }
    public Intent setClassName(Context c, String cls) { return this; }
    public Intent setComponent(ComponentName c) { component = c; return this; }
    public ComponentName getComponent() { return component; }
    public Bundle getExtras() { return extras; }
    public boolean hasExtra(String k) { return extras.containsKey(k); }
    public Intent putExtra(String k, String v) { extras.putObject(k, v); return this; }
    public Intent putExtra(String k, int v) { extras.putObject(k, v); return this; }
    public Intent putExtra(String k, long v) { extras.putObject(k, v); return this; }
    public Intent putExtra(String k, boolean v) { extras.putObject(k, v); return this; }
    public Intent putExtra(String k, float v) { extras.putObject(k, v); return this; }
    public Intent putExtra(String k, String[] v) { extras.putObject(k, v); return this; }
    public Intent putExtra(String k, Uri v) { extras.putObject(k, v); return this; }
    public Intent putExtra(String k, Intent v) { extras.putObject(k, v); return this; }
    public Intent putExtra(String k, Object v) { extras.putObject(k, v); return this; }
    public String getStringExtra(String k) { Object v = extras.get(k); return v == null ? null : v.toString(); }
    public int getIntExtra(String k, int d) { Object v = extras.get(k); return v instanceof Number ? ((Number) v).intValue() : d; }
    public long getLongExtra(String k, long d) { Object v = extras.get(k); return v instanceof Number ? ((Number) v).longValue() : d; }
    public boolean getBooleanExtra(String k, boolean d) { Object v = extras.get(k); return v instanceof Boolean ? (Boolean) v : d; }
    public String[] getStringArrayExtra(String k) { Object v = extras.get(k); return v instanceof String[] ? (String[]) v : null; }
    @SuppressWarnings("unchecked")
    public <T> T getParcelableExtra(String k) { return (T) extras.get(k); }
    @SuppressWarnings("unchecked")
    public <T> T getParcelableExtra(String k, Class<T> c) { return (T) extras.get(k); }
}
