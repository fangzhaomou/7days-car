package android.net;

import android.os.Binder;
import android.os.IBinder;
import android.os.IInterface;
import android.os.Parcel;
import android.os.RemoteException;

/**
 * Android 11 (API 30) Hidden API 编译期 Stub，运行时由系统 framework-tethering.jar 提供真实实现。
 */
public interface IIntResultListener extends IInterface {
    void onResult(int resultCode) throws RemoteException;

    abstract class Stub extends Binder implements IIntResultListener {
        public Stub() {
            throw new RuntimeException("Stub!");
        }

        public static IIntResultListener asInterface(IBinder obj) {
            throw new RuntimeException("Stub!");
        }

        @Override
        public IBinder asBinder() {
            throw new RuntimeException("Stub!");
        }

        @Override
        public boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
            throw new RuntimeException("Stub!");
        }
    }
}
