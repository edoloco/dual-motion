package android.view;

public interface MenuItem {
    int getItemId();
    int getGroupId();
    int getOrder();
    CharSequence getTitle();
    MenuItem setTitle(CharSequence t);
    MenuItem setCheckable(boolean b);
    MenuItem setChecked(boolean b);
    boolean isChecked();
    MenuItem setEnabled(boolean b);
    boolean isEnabled();
    MenuItem setVisible(boolean b);
}
