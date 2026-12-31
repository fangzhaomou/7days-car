package android.window;

import android.graphics.Rect;
import android.os.Parcel;
import android.os.Parcelable;

/**
 * Android 11 (API 30) Hidden API 编译期 Stub，运行时由系统 framework.jar 提供真实实现。
 */
public final class WindowContainerTransaction implements Parcelable {
    public WindowContainerTransaction() {
        throw new RuntimeException("Stub!");
    }

    public WindowContainerTransaction setBounds(WindowContainerToken container, Rect bounds) {
        throw new RuntimeException("Stub!");
    }

    public WindowContainerTransaction setScreenSizeDp(WindowContainerToken container, int w, int h) {
        throw new RuntimeException("Stub!");
    }

    public WindowContainerTransaction setSmallestScreenWidthDp(WindowContainerToken container, int widthDp) {
        throw new RuntimeException("Stub!");
    }

    public WindowContainerTransaction setWindowingMode(WindowContainerToken container, int windowingMode) {
        throw new RuntimeException("Stub!");
    }

    public WindowContainerTransaction setHidden(WindowContainerToken container, boolean hidden) {
        throw new RuntimeException("Stub!");
    }

    public WindowContainerTransaction reparent(WindowContainerToken child, WindowContainerToken parent, boolean onTop) {
        throw new RuntimeException("Stub!");
    }

    public WindowContainerTransaction reorder(WindowContainerToken child, boolean onTop) {
        throw new RuntimeException("Stub!");
    }

    @Override
    public int describeContents() {
        throw new RuntimeException("Stub!");
    }

    @Override
    public void writeToParcel(Parcel dest, int flags) {
        throw new RuntimeException("Stub!");
    }

    public static final Creator<WindowContainerTransaction> CREATOR = new Creator<WindowContainerTransaction>() {
        @Override
        public WindowContainerTransaction createFromParcel(Parcel in) {
            throw new RuntimeException("Stub!");
        }

        @Override
        public WindowContainerTransaction[] newArray(int size) {
            throw new RuntimeException("Stub!");
        }
    };
}
