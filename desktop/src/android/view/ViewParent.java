package android.view;

public interface ViewParent {
    default void requestDisallowInterceptTouchEvent(boolean b) { }
}
