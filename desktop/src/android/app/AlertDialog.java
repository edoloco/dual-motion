package android.app;

import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Diálogo con título, mensaje o lista, una vista propia y hasta tres botones (como AlertDialog de Android). */
public class AlertDialog extends Dialog {
    public static final int BUTTON_POSITIVE = -1, BUTTON_NEGATIVE = -2, BUTTON_NEUTRAL = -3;

    private CharSequence message;
    private View view;
    private CharSequence[] items;
    private DialogInterface.OnClickListener itemsL;
    private final CharSequence[] btnText = new CharSequence[3];
    private final DialogInterface.OnClickListener[] btnL = new DialogInterface.OnClickListener[3];
    private final Button[] buttons = new Button[3];
    private TextView msgView;

    protected AlertDialog(Context c) { super(c); }
    protected AlertDialog(Context c, int theme) { super(c); }

    public void setMessage(CharSequence m) { message = m; if (msgView != null) msgView.setText(m); }
    public void setView(View v) { view = v; }
    public void setButton(int which, CharSequence text, DialogInterface.OnClickListener l) { int i = -which - 1; btnText[i] = text; btnL[i] = l; }
    /** El botón (BUTTON_POSITIVE, …): darle otro OnClickListener evita que cierre solo, como en Android. */
    public Button getButton(int which) { int i = -which - 1; return i >= 0 && i < 3 ? buttons[i] : null; }

    private float dp(float v) { return v * ctx.getResources().getDisplayMetrics().density; }

    @Override protected View build() {
        final LinearLayout col = new LinearLayout(ctx) {
            private LinearLayout.LayoutParams bodyLp;
            @Override protected void onMeasure(int wSpec, int hSpec) {
                View body = getChildAt(0);
                if (body == null) { super.onMeasure(wSpec, hSpec); return; }
                if (bodyLp == null) bodyLp = (LinearLayout.LayoutParams) body.getLayoutParams();
                bodyLp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                bodyLp.weight = 0;
                super.onMeasure(wSpec, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
                int max = MeasureSpec.getSize(hSpec);
                if (MeasureSpec.getMode(hSpec) != MeasureSpec.UNSPECIFIED && getMeasuredHeight() > max) {
                    bodyLp.height = 0;
                    bodyLp.weight = 1;
                    super.onMeasure(wSpec, MeasureSpec.makeMeasureSpec(max, MeasureSpec.EXACTLY));
                }
            }
        };
        col.setOrientation(LinearLayout.VERTICAL);
        ScrollView sc = new ScrollView(ctx);
        LinearLayout body = new LinearLayout(ctx);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding((int) dp(22), (int) dp(14), (int) dp(22), (int) dp(4));
        sc.addView(body, new FrameLayout.LayoutParams(-1, -2));
        col.addView(sc, new LinearLayout.LayoutParams(-1, -2));
        if (title != null && title.length() > 0) {
            TextView t = new TextView(ctx);
            t.setText(title);
            t.setTextSize(19);
            t.setTypeface(Typeface.DEFAULT_BOLD);
            t.setTextColor(android.content.res.Skin.title);
            t.setPadding(0, 0, 0, (int) dp(10));
            body.addView(t, new LinearLayout.LayoutParams(-1, -2));
        }
        if (message != null) {
            msgView = new TextView(ctx);
            msgView.setText(message);
            msgView.setTextSize(15);
            msgView.setTextColor(android.content.res.Skin.message);
            msgView.setPadding(0, 0, 0, (int) dp(8));
            body.addView(msgView, new LinearLayout.LayoutParams(-1, -2));
        }
        if (items != null) {
            for (int i = 0; i < items.length; i++) {
                final int k = i;
                TextView it = new TextView(ctx);
                it.setText(items[i]);
                it.setTextSize(15.5f);
                it.setTextColor(android.content.res.Skin.title);
                it.setGravity(Gravity.CENTER_VERTICAL);
                it.setPadding((int) dp(4), (int) dp(11), (int) dp(4), (int) dp(11));
                it.setOnClickListener(v -> { dismiss(); if (itemsL != null) itemsL.onClick(this, k); });
                body.addView(it, new LinearLayout.LayoutParams(-1, -2));
            }
        }
        if (view != null) {
            ViewGroup.LayoutParams lp = view.getLayoutParams();
            body.addView(view, new LinearLayout.LayoutParams(-1, lp != null && lp.height >= 0 ? lp.height : -2));
        }
        boolean any = btnText[0] != null || btnText[1] != null || btnText[2] != null;
        if (any) {
            LinearLayout row = new LinearLayout(ctx);
            row.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            row.setPadding((int) dp(12), (int) dp(6), (int) dp(12), (int) dp(10));
            // neutro a la izquierda, después negativo y positivo (como Material)
            int[] order = {2, 1, 0};
            for (int i : order) {
                if (btnText[i] == null) continue;
                final int which = -i - 1;
                Button b = new Button(ctx);
                b.setText(btnText[i].toString().toUpperCase());
                b.setTextSize(14);
                b.setTypeface(Typeface.DEFAULT_BOLD);
                b.setTextColor(android.content.res.Skin.button);
                GradientDrawable g = new GradientDrawable();
                g.setColor(0x00000000);
                g.setCornerRadius(dp(6));
                b.setBackground(g);
                final DialogInterface.OnClickListener l = btnL[i];
                b.setOnClickListener(v -> { dismiss(); if (l != null) l.onClick(this, which); });
                buttons[i] = b;
                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-2, -2);
                if (i == 2) { blp.weight = 0; }
                row.addView(b, blp);
                if (i == 2 && (btnText[1] != null || btnText[0] != null)) {
                    View sp = new View(ctx);
                    row.addView(sp, new LinearLayout.LayoutParams(0, 1, 1));
                }
            }
            col.addView(row, new LinearLayout.LayoutParams(-1, -2));
        }
        return col;
    }

    @Override protected void onEnter(javax.swing.JDialog jd) {
        jd.getRootPane().registerKeyboardAction(e -> {
            java.awt.Component f = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
            if (f instanceof javax.swing.JTextArea) return;
            if (buttons[0] != null) buttons[0].performClick();
        }, javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ENTER, 0), javax.swing.JComponent.WHEN_IN_FOCUSED_WINDOW);
    }

    public static class Builder {
        private final Context ctx;
        private CharSequence title, message;
        private View view;
        private CharSequence[] items;
        private DialogInterface.OnClickListener itemsL;
        private final CharSequence[] btnText = new CharSequence[3];
        private final DialogInterface.OnClickListener[] btnL = new DialogInterface.OnClickListener[3];
        private boolean cancelable = true;
        private DialogInterface.OnDismissListener dismissL;
        private DialogInterface.OnCancelListener cancelL;

        public Builder(Context c) { ctx = c; }
        public Builder(Context c, int theme) { ctx = c; }
        public Context getContext() { return ctx; }
        public Builder setTitle(CharSequence t) { title = t; return this; }
        public Builder setTitle(int r) { return this; }
        public Builder setMessage(CharSequence m) { message = m; return this; }
        public Builder setView(View v) { view = v; return this; }
        public Builder setIcon(int r) { return this; }
        public Builder setItems(CharSequence[] it, DialogInterface.OnClickListener l) { items = it; itemsL = l; return this; }
        public Builder setPositiveButton(CharSequence t, DialogInterface.OnClickListener l) { btnText[0] = t; btnL[0] = l; return this; }
        public Builder setNegativeButton(CharSequence t, DialogInterface.OnClickListener l) { btnText[1] = t; btnL[1] = l; return this; }
        public Builder setNeutralButton(CharSequence t, DialogInterface.OnClickListener l) { btnText[2] = t; btnL[2] = l; return this; }
        public Builder setCancelable(boolean b) { cancelable = b; return this; }
        public Builder setOnDismissListener(DialogInterface.OnDismissListener l) { dismissL = l; return this; }
        public Builder setOnCancelListener(DialogInterface.OnCancelListener l) { cancelL = l; return this; }
        public AlertDialog create() {
            AlertDialog d = new AlertDialog(ctx);
            d.setTitle(title);
            d.message = message;
            d.view = view;
            d.items = items;
            d.itemsL = itemsL;
            System.arraycopy(btnText, 0, d.btnText, 0, 3);
            System.arraycopy(btnL, 0, d.btnL, 0, 3);
            d.setCancelable(cancelable);
            d.setOnDismissListener(dismissL);
            d.setOnCancelListener(cancelL);
            return d;
        }
        public AlertDialog show() { AlertDialog d = create(); d.show(); return d; }
    }
}
