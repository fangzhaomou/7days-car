package android.window;

import android.os.Parcel;
import android.os.Parcelable;

/**
 * Android 11 (API 30) Hidden API 编译期 Stub，运行时由系统 framework.jar 提供真实实现。
 */
public final class WindowContainerToken implements Parcelable {
    private WindowContainerToken() {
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

    public static final Creator<WindowContainerToken> CREATOR = new Creator<WindowContainerToken>() {
        @Override
        public WindowContainerToken createFromParcel(Parcel in) {
            throw new RuntimeException("Stub!");
        }

        @Override
        public WindowContainerToken[] newArray(int size) {
            throw new RuntimeException("Stub!");
        }
    };
}
