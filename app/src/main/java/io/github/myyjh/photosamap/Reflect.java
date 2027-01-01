package io.github.myyjh.photosamap;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/** Small reflection helper replacing the legacy XposedHelpers calls after the API 102 migration. */
final class Reflect {
    private Reflect() {}

    static Class<?> findClass(String name, ClassLoader loader) throws ClassNotFoundException {
        return Class.forName(name, false, loader);
    }

    static Field field(Class<?> owner, String name) throws NoSuchFieldException {
        for (Class<?> c = owner; c != null; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException ignored) {
            }
        }
        throw new NoSuchFieldException(owner.getName() + "#" + name);
    }

    static Object getObjectField(Object target, String name) throws Throwable {
        return field(target.getClass(), name).get(target);
    }

    static double getDoubleField(Object target, String name) throws Throwable {
        return field(target.getClass(), name).getDouble(target);
    }

    static float getFloatField(Object target, String name) throws Throwable {
        return field(target.getClass(), name).getFloat(target);
    }

    static Method method(Class<?> owner, String name, Class<?>... parameterTypes) throws NoSuchMethodException {
        for (Class<?> c = owner; c != null; c = c.getSuperclass()) {
            try {
                Method m = c.getDeclaredMethod(name, parameterTypes);
                m.setAccessible(true);
                return m;
            } catch (NoSuchMethodException ignored) {
            }
        }
        throw new NoSuchMethodException(owner.getName() + "#" + name);
    }

    static Object callMethod(Object target, String name, Object... args) throws Throwable {
        if (target == null) throw new NullPointerException("target == null");
        Method chosen = null;
        for (Class<?> c = target.getClass(); c != null && chosen == null; c = c.getSuperclass()) {
            for (Method m : c.getDeclaredMethods()) {
                if (!m.getName().equals(name) || m.getParameterCount() != args.length) continue;
                Class<?>[] types = m.getParameterTypes();
                boolean ok = true;
                for (int i = 0; i < types.length; i++) {
                    if (args[i] == null) {
                        if (types[i].isPrimitive()) { ok = false; break; }
                    } else if (!wrap(types[i]).isInstance(args[i])) {
                        ok = false;
                        break;
                    }
                }
                if (ok) {
                    chosen = m;
                    break;
                }
            }
        }
        if (chosen == null) throw new NoSuchMethodException(target.getClass().getName() + "#" + name);
        chosen.setAccessible(true);
        try {
            return chosen.invoke(target, args);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }

    private static Class<?> wrap(Class<?> c) {
        if (!c.isPrimitive()) return c;
        if (c == int.class) return Integer.class;
        if (c == long.class) return Long.class;
        if (c == boolean.class) return Boolean.class;
        if (c == float.class) return Float.class;
        if (c == double.class) return Double.class;
        if (c == short.class) return Short.class;
        if (c == byte.class) return Byte.class;
        if (c == char.class) return Character.class;
        return c;
    }
}
