package android.widget;

import android.content.Context;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class ArrayAdapter<T> implements SpinnerAdapter {
    private final List<T> items;
    public ArrayAdapter(Context c, int layout, T[] items) { this.items = new ArrayList<>(Arrays.asList(items)); }
    public ArrayAdapter(Context c, int layout, List<T> items) { this.items = new ArrayList<>(items); }
    public void setDropDownViewResource(int r) { }
    @Override public int getCount() { return items.size(); }
    @Override public T getItem(int i) { return items.get(i); }
    @Override public long getItemId(int i) { return i; }
    public void add(T t) { items.add(t); }
    public void clear() { items.clear(); }
    public void notifyDataSetChanged() { }
}
