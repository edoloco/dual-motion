package android.view;

/** Ventana: en el escritorio casi todo da lo mismo (pantalla completa, teclado en pantalla, barras). */
public class Window {
    private final WindowManager.LayoutParams attrs = new WindowManager.LayoutParams();
    private View decor;
    public Window(View decor) { this.decor = decor; }
    public void addFlags(int f) { attrs.flags |= f; }
    public void clearFlags(int f) { attrs.flags &= ~f; }
    public void setFlags(int f, int mask) { attrs.flags = (attrs.flags & ~mask) | (f & mask); }
    public WindowManager.LayoutParams getAttributes() { return attrs; }
    public void setAttributes(WindowManager.LayoutParams a) { }
    public View getDecorView() { return decor; }
    public void setDecor(View v) { decor = v; }
    public void setSoftInputMode(int m) { }
    public void setLayout(int w, int h) { attrs.width = w; attrs.height = h; }
    public void setBackgroundDrawable(android.graphics.drawable.Drawable d) { }
    public void setBackgroundDrawableResource(int r) { }
    public void setStatusBarColor(int c) { }
    public void setNavigationBarColor(int c) { }
    public void setGravity(int g) { attrs.gravity = g; }
    public void setDimAmount(float a) { }
    public void setType(int t) { }
    public View findViewById(int id) { return null; }
}
