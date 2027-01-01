package android.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;

import java.awt.Color;
import java.awt.Font;
import java.util.ArrayList;

import javax.swing.BorderFactory;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.JTextComponent;

/** Campo para escribir: un JTextField (o JTextArea si es de varias líneas) dentro de la vista. */
public class EditText extends TextView {
    public interface OnEditorActionListener { boolean onEditorAction(TextView v, int actionId, android.view.KeyEvent e); }

    private JTextComponent field;
    private boolean multi, selectAllOnFocus, numeric, focused;
    private int minL = 1, maxL = 1;
    private final ArrayList<TextWatcher> watchers = new ArrayList<>();
    private OnEditorActionListener action;
    private final Editable editable = new Editable() {
        @Override public int length() { return field.getText().length(); }
        @Override public char charAt(int i) { return field.getText().charAt(i); }
        @Override public CharSequence subSequence(int a, int b) { return field.getText().subSequence(a, b); }
        @Override public String toString() { return field.getText(); }
        @Override public void clear() { field.setText(""); }
        @Override public Editable append(CharSequence s) { field.setText(field.getText() + s); return this; }
        @Override public Editable replace(int st, int en, CharSequence s) { String t = field.getText(); field.setText(t.substring(0, st) + s + t.substring(en)); return this; }
    };

    public EditText(Context c) {
        super(c);
        float d = c.getResources().getDisplayMetrics().density;
        setPadding((int) (4 * d), (int) (8 * d), (int) (4 * d), (int) (8 * d));
        make(false, "");
    }

    private void make(boolean area, String keep) {
        if (field != null) component().remove(field);
        if (area) { JTextArea a = new JTextArea(); a.setLineWrap(true); a.setWrapStyleWord(true); field = a; }
        else {
            JTextField f = new JTextField();
            f.addActionListener(e -> {
                if (action != null && action.onEditorAction(this, 6, null)) return;
                // Enter en un campo de una línea = el botón de aceptar del diálogo (el campo se lo tragaba)
                javax.swing.JRootPane rp = javax.swing.SwingUtilities.getRootPane(f);
                java.awt.event.ActionListener al = rp == null ? null
                        : rp.getActionForKeyStroke(javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ENTER, 0));
                if (al != null) al.actionPerformed(e);
            });
            field = f;
        }
        field.setOpaque(false);
        field.setBorder(BorderFactory.createEmptyBorder());
        field.setText(keep);
        field.setCaretColor(new Color(android.content.res.Skin.title, true));
        field.setSelectionColor(new Color((android.content.res.Skin.accent & 0x00FFFFFF) | 0x66000000, true));
        applyFont();
        field.getDocument().addDocumentListener(new DocumentListener() {
            private void fire() {
                for (TextWatcher w : new ArrayList<>(watchers)) { w.onTextChanged(editable, 0, 0, 0); w.afterTextChanged(editable); }
                invalidate();
            }
            @Override public void insertUpdate(DocumentEvent e) { fire(); }
            @Override public void removeUpdate(DocumentEvent e) { fire(); }
            @Override public void changedUpdate(DocumentEvent e) { }
        });
        field.addFocusListener(new java.awt.event.FocusAdapter() {
            @Override public void focusGained(java.awt.event.FocusEvent e) {
                focused = true; invalidate();
                if (selectAllOnFocus) javax.swing.SwingUtilities.invokeLater(field::selectAll);
            }
            @Override public void focusLost(java.awt.event.FocusEvent e) { focused = false; invalidate(); }
        });
        if (numeric) addNumericFilter();
        field.putClientProperty("dm.view", this);
        component().add(field);
        requestLayout();
    }

    private void applyFont() {
        Paint p = getPaint();
        Font f = new Font(android.graphics.Typeface.DEFAULT == p.getTypeface() || p.getTypeface() == null ? "Segoe UI" : "Segoe UI",
                p.getTypeface() != null && p.getTypeface().isBold() ? Font.BOLD : Font.PLAIN, 12).deriveFont(p.getTextSize());
        field.setFont(f);
        field.setForeground(new Color(getCurrentTextColor() | 0xFF000000, true));
    }

    private void addNumericFilter() {
        ((javax.swing.text.AbstractDocument) field.getDocument()).setDocumentFilter(new javax.swing.text.DocumentFilter() {
            @Override public void insertString(FilterBypass fb, int o, String s, javax.swing.text.AttributeSet a) throws javax.swing.text.BadLocationException {
                if (s != null && s.matches("[0-9.,\\-]*")) super.insertString(fb, o, s, a);
            }
            @Override public void replace(FilterBypass fb, int o, int l, String s, javax.swing.text.AttributeSet a) throws javax.swing.text.BadLocationException {
                if (s == null || s.matches("[0-9.,\\-]*")) super.replace(fb, o, l, s, a);
            }
        });
    }

    public JTextComponent field() { return field; }
    @Override public Editable getText() { return editable; }
    @Override public void setText(CharSequence s) { if (field != null) field.setText(s == null ? "" : s.toString()); }
    @Override public void append(CharSequence s) { field.setText(field.getText() + s); }
    @Override public int length() { return field.getText().length(); }
    public void setSelection(int i) { field.setCaretPosition(Math.max(0, Math.min(i, field.getText().length()))); }
    public void setSelection(int a, int b) { field.select(a, b); }
    public void selectAll() { field.selectAll(); }
    public void setSelectAllOnFocus(boolean b) { selectAllOnFocus = b; }
    public int getSelectionStart() { return field.getSelectionStart(); }
    public int getSelectionEnd() { return field.getSelectionEnd(); }
    public void addTextChangedListener(TextWatcher w) { watchers.add(w); }
    public void removeTextChangedListener(TextWatcher w) { watchers.remove(w); }
    public void setOnEditorActionListener(OnEditorActionListener l) { action = l; }
    public void setImeOptions(int o) { }
    public void setFilters(Object[] f) { }
    public void setKeyListener(Object k) { }
    public void setCursorVisible(boolean b) { }
    public void setInputType(int t) {
        boolean m = (t & InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0;
        numeric = (t & InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_NUMBER || (t & InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_PHONE;
        if (m != multi) { multi = m; if (m && maxL == 1) maxL = Integer.MAX_VALUE; make(m, field.getText()); }
        else if (numeric) addNumericFilter();
    }
    @Override public void setSingleLine(boolean b) {
        boolean m = !b;
        if (m != multi) { multi = m; maxL = m ? Integer.MAX_VALUE : 1; make(m, field == null ? "" : field.getText()); }
    }
    @Override public void setMaxLines(int n) { maxL = n; if (n > 1 && !multi) { multi = true; make(true, field.getText()); } requestLayout(); }
    @Override public void setMinLines(int n) { minL = n; if (n > 1 && !multi) { multi = true; maxL = Math.max(maxL, n); make(true, field.getText()); } requestLayout(); }
    @Override public void setLines(int n) { setMinLines(n); setMaxLines(n); }
    @Override public void setTextSize(int unit, float v) { super.setTextSize(unit, v); if (field != null) applyFont(); }
    @Override public void setTypeface(android.graphics.Typeface t) { super.setTypeface(t); if (field != null) applyFont(); }
    @Override public void setTextColor(int c) { super.setTextColor(c); if (field != null) applyFont(); }
    @Override public boolean requestFocus() { return field.requestFocusInWindow(); }
    @Override public boolean hasFocus() { return field.isFocusOwner(); }
    @Override public boolean isFocused() { return field.isFocusOwner(); }

    @Override protected void onMeasure(int wSpec, int hSpec) {
        int wMode = MeasureSpec.getMode(wSpec), wSize = MeasureSpec.getSize(wSpec);
        float d = getResources().getDisplayMetrics().density;
        int w = wMode == MeasureSpec.EXACTLY ? wSize : wMode == MeasureSpec.AT_MOST ? wSize : (int) (200 * d);
        int lines = 1;
        if (multi) {
            int content = Math.max(1, field.getText().split("\n", -1).length);
            int cw = Math.max(1, w - getPaddingLeft() - getPaddingRight());
            int fm = field.getFontMetrics(field.getFont()).stringWidth(field.getText());
            content = Math.max(content, (int) Math.ceil(fm / (float) cw));
            lines = Math.max(minL, Math.min(maxL, content));
        }
        int lh = field.getFontMetrics(field.getFont()).getHeight();
        int h = lines * lh + getPaddingTop() + getPaddingBottom() + (int) (2 * d);
        setMeasuredDimension(w, resolveSize(Math.max(h, getSuggestedMinimumHeight()), hSpec));
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        field.setBounds(getPaddingLeft(), getPaddingTop(), Math.max(0, r - l - getPaddingLeft() - getPaddingRight()),
                Math.max(0, b - t - getPaddingTop() - getPaddingBottom()));
    }

    @Override protected void onDraw(Canvas c) {
        float d = getResources().getDisplayMetrics().density;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(focused ? android.content.res.Skin.accent : android.content.res.Skin.weak);
        float lw = (focused ? 2 : 1) * d;
        c.drawRect(getPaddingLeft(), getHeight() - lw - d, getWidth() - getPaddingRight(), getHeight() - d, p);
        if (field.getText().isEmpty() && hint != null) {
            Paint hp = new Paint(Paint.ANTI_ALIAS_FLAG);
            hp.setTextSize(getTextSize());
            hp.setColor(android.content.res.Skin.weak);
            java.awt.FontMetrics fm = field.getFontMetrics(field.getFont());
            c.drawText(hint.toString(), getPaddingLeft() + 2, getPaddingTop() + fm.getAscent(), hp);
        }
    }
}
