package android.window;

import android.app.ActivityManager;
import android.view.SurfaceControl;
import java.util.List;

/**
 * Android 11 (API 30) Hidden API 编译期 Stub，运行时由系统 framework.jar 提供真实实现。
 */
public class TaskOrganizer {
    public TaskOrganizer() {
        throw new RuntimeException("Stub!");
    }

    public void registerOrganizer(int windowingMode) {
        throw new RuntimeException("Stub!");
    }

    public void unregisterOrganizer() {
        throw new RuntimeException("Stub!");
    }

    public static ActivityManager.RunningTaskInfo createRootTask(int displayId, int windowingMode) {
        throw new RuntimeException("Stub!");
    }

    public static boolean deleteRootTask(WindowContainerToken task) {
        throw new RuntimeException("Stub!");
    }

    public static List<ActivityManager.RunningTaskInfo> getChildTasks(
            WindowContainerToken parent,
            int[] activityTypes
    ) {
        throw new RuntimeException("Stub!");
    }

    public static List<ActivityManager.RunningTaskInfo> getRootTasks(
            int displayId,
            int[] activityTypes
    ) {
        throw new RuntimeException("Stub!");
    }

    public static void applyTransaction(WindowContainerTransaction t) {
        throw new RuntimeException("Stub!");
    }

    public void onTaskAppeared(ActivityManager.RunningTaskInfo taskInfo, SurfaceControl leash) {
        throw new RuntimeException("Stub!");
    }

    public void onTaskVanished(ActivityManager.RunningTaskInfo taskInfo) {
        throw new RuntimeException("Stub!");
    }

    public void onTaskInfoChanged(ActivityManager.RunningTaskInfo taskInfo) {
        throw new RuntimeException("Stub!");
    }
}
