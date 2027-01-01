package io.github.myyjh.photosamap;

import android.graphics.Bitmap;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.WeakHashMap;

/** Pulls the original marker bitmap out of a Google Maps BitmapDescriptor wrapper. */
final class IconUtil {
    private IconUtil() {}

    private static final Map<Object, Bitmap> BY_DESCRIPTOR =
            Collections.synchronizedMap(new WeakHashMap<Object, Bitmap>());

    /** Called after BitmapDescriptorFactory.fromBitmap(Bitmap) in Photos' obfuscated form. */
    static void register(Object descriptor, Bitmap bitmap) {
        if (descriptor != null && bitmap != null) BY_DESCRIPTOR.put(descriptor, bitmap);
    }

    static Bitmap fromDescriptor(Object descriptor) {
        if (descriptor == null) return null;
        try {
            Bitmap known = BY_DESCRIPTOR.get(descriptor);
            if (known != null) return known;
            return find(descriptor, 0, new IdentityHashMap<Object, Boolean>());
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Bitmap find(Object value, int depth, IdentityHashMap<Object, Boolean> seen) {
        if (value == null || depth > 3) return null;
        if (value instanceof Bitmap) return (Bitmap) value;
        if (seen.put(value, Boolean.TRUE) != null) return null;
        String cn = value.getClass().getName();
        if (cn.startsWith("android.") || cn.startsWith("androidx.") || cn.startsWith("java.")
                || cn.startsWith("dalvik.") || cn.startsWith("libcore.")) return null;
        Class<?> c = value.getClass();
        while (c != null && c != Object.class) {
            Field[] fields;
            try {
                fields = c.getDeclaredFields();
            } catch (Throwable t) {
                break;
            }
            for (Field f : fields) {
                if (Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive()) continue;
                Object child;
                try {
                    f.setAccessible(true);
                    child = f.get(value);
                } catch (Throwable t) {
                    continue;
                }
                if (child == null) continue;
                if (child instanceof Bitmap) return (Bitmap) child;
                Bitmap b = find(child, depth + 1, seen);
                if (b != null) return b;
            }
            c = c.getSuperclass();
        }
        return null;
    }
}
