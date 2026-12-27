package tvcast;

import android.view.Surface;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

/** A full-screen SurfaceFlinger layer above every window, using the same hidden API as scrcpy. */
final class Layer {
    private static final int Z_ORDER = Integer.MAX_VALUE - 1;

    final Surface surface;
    private final Class<?> controlType;
    private final Object control;

    Layer(int width, int height) throws Exception {
        controlType = Class.forName("android.view.SurfaceControl");
        Class<?> sessionType = Class.forName("android.view.SurfaceSession");
        Class<?> builderType = Class.forName("android.view.SurfaceControl$Builder");
        Object builder = builderType.getConstructor(sessionType)
                .newInstance(sessionType.getConstructor().newInstance());
        builderType.getMethod("setName", String.class).invoke(builder, "tvcast");
        builderType.getMethod("setSize", int.class, int.class).invoke(builder, width, height);
        control = builderType.getMethod("build").invoke(builder);

        transaction("openTransaction");
        try {
            controlType.getMethod("setLayer", int.class).invoke(control, Z_ORDER);
            controlType.getMethod("setPosition", float.class, float.class).invoke(control, 0f, 0f);
            controlType.getMethod("show").invoke(control);
        } finally {
            transaction("closeTransaction");
        }

        Constructor<Surface> constructor = Surface.class.getDeclaredConstructor();
        constructor.setAccessible(true);
        surface = constructor.newInstance();
        Method copyFrom = Surface.class.getMethod("copyFrom", controlType);
        copyFrom.invoke(surface, control);
    }

    void release() {
        surface.release();
        try {
            transaction("openTransaction");
            try {
                controlType.getMethod("destroy").invoke(control);
            } finally {
                transaction("closeTransaction");
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private void transaction(String name) throws Exception {
        controlType.getMethod(name).invoke(null);
    }

    static int[] displaySize() throws Exception {
        Class<?> type = Class.forName("android.hardware.display.DisplayManagerGlobal");
        Object global = type.getMethod("getInstance").invoke(null);
        Object info = type.getMethod("getDisplayInfo", int.class).invoke(global, 0);
        return new int[] {
            info.getClass().getField("logicalWidth").getInt(info),
            info.getClass().getField("logicalHeight").getInt(info)
        };
    }
}
