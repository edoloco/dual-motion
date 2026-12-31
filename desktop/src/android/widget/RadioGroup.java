package android.widget;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

public class RadioGroup extends LinearLayout {
    public interface OnCheckedChangeListener { void onCheckedChanged(RadioGroup g, int checkedId); }
    private int checkedId = -1;
    private OnCheckedChangeListener l;
    private boolean busy;

    public RadioGroup(Context c) { super(c); setOrientation(VERTICAL); }

    @Override public void addView(View v, int index, ViewGroup.LayoutParams p) {
        super.addView(v, index, p);
        if (v instanceof RadioButton) {
            RadioButton rb = (RadioButton) v;
            if (rb.getId() == View.NO_ID) rb.setId(View.generateViewId());
            if (rb.isChecked()) set(rb.getId());
            rb.internal.add((b, on) -> { if (on && !busy) set(b.getId()); });
        }
    }
    private void set(int id) {
        busy = true;
        for (int i = 0; i < getChildCount(); i++) {
            View v = getChildAt(i);
            if (v instanceof RadioButton) ((RadioButton) v).setChecked(v.getId() == id);
        }
        busy = false;
        boolean changed = checkedId != id;
        checkedId = id;
        if (changed && l != null) l.onCheckedChanged(this, id);
    }
    public void check(int id) { set(id); }
    public void clearCheck() { set(-1); }
    public int getCheckedRadioButtonId() { return checkedId; }
    public void setOnCheckedChangeListener(OnCheckedChangeListener x) { l = x; }
}
