package top.niunaijun.blackbox.utils;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import top.niunaijun.blackbox.BlackBoxCore;


public class AttributionSourceUtils {
    private static final String TAG = "AttributionSourceUtils";

    public static void fixAttributionSourceInArgs(Object[] args) {
        if (args == null) return;

        for (Object arg : args) {
            if (arg == null) continue;
            String name = arg.getClass().getName();
            if (name.contains("AttributionSource")) {
                try {
                    fixAttributionSourceUid(arg);
                } catch (Throwable t) {
                    Slog.w(TAG, "Failed to fix AttributionSource in args: " + t.getMessage());
                }
            } else if (name.contains("Bundle")) {
                try {
                    fixAttributionSourceInBundle(arg);
                } catch (Throwable t) {
                    Slog.w(TAG, "Failed to fix AttributionSource in Bundle: " + t.getMessage());
                }
            }
        }
    }

    /**
     * On Android 12–15, android.content.AttributionSource stores uid/packageName
     * inside the nested mAttributionSourceState (AttributionSourceState) field.
     * System services verify that uid/packageName match the calling host UID.
     */
    public static void fixAttributionSourceUid(Object attributionSource) {
        if (attributionSource == null) return;
        int hostUid = BlackBoxCore.getHostUid();
        String hostPkg = BlackBoxCore.getHostPkg();
        fixAttributionSourceRecursive(attributionSource, hostUid, hostPkg, 0);
    }

    private static void fixAttributionSourceRecursive(Object source, int hostUid, String hostPkg, int depth) {
        if (source == null || depth > 8) return;
        try {
            Class<?> cls = source.getClass();

            // 1. Primary path (Android 12–15): nested mAttributionSourceState
            try {
                Field stateField = findField(cls, "mAttributionSourceState");
                if (stateField != null) {
                    stateField.setAccessible(true);
                    Object state = stateField.get(source);
                    if (state != null) {
                        fixStateObject(state, hostUid, hostPkg);
                        // Traverse chained next AttributionSourceState if present
                        Object[] nextArr = readNextArray(state);
                        if (nextArr != null) {
                            for (Object nextState : nextArr) {
                                fixStateObject(nextState, hostUid, hostPkg);
                            }
                        }
                    }
                }
            } catch (Throwable t) {
                Slog.w(TAG, "Error fixing mAttributionSourceState: " + t.getMessage());
            }

            // 2. Fallback: direct fields/setters on the AttributionSource object itself
            setIntField(source, new String[]{"mUid", "uid", "mCallingUid", "callingUid", "mSourceUid", "sourceUid"}, hostUid);
            setStringField(source, new String[]{"mPackageName", "packageName", "mSourcePackage", "sourcePackage"}, hostPkg);
            try {
                Method setUidMethod = cls.getDeclaredMethod("setUid", int.class);
                setUidMethod.setAccessible(true);
                setUidMethod.invoke(source, hostUid);
            } catch (Throwable ignored) {
            }

            // 3. Follow getNext() / mNext if chained
            try {
                Field nextField = findField(cls, "mNext");
                if (nextField != null) {
                    nextField.setAccessible(true);
                    Object nextObj = nextField.get(source);
                    if (nextObj != null && nextObj != source) {
                        fixAttributionSourceRecursive(nextObj, hostUid, hostPkg, depth + 1);
                    }
                }
            } catch (Throwable ignored) {
            }
        } catch (Throwable t) {
            Slog.w(TAG, "Error fixing AttributionSource: " + t.getMessage());
        }
    }

    private static void fixStateObject(Object state, int hostUid, String hostPkg) {
        if (state == null) return;
        setIntField(state, new String[]{"uid", "mUid"}, hostUid);
        setStringField(state, new String[]{"packageName", "mPackageName"}, hostPkg);
    }

    private static Object[] readNextArray(Object state) {
        try {
            Field nextField = findField(state.getClass(), "next");
            if (nextField != null) {
                nextField.setAccessible(true);
                Object val = nextField.get(state);
                if (val instanceof Object[]) {
                    return (Object[]) val;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static Field findField(Class<?> cls, String name) {
        Class<?> current = cls;
        while (current != null && current != Object.class) {
            try {
                return current.getDeclaredField(name);
            } catch (NoSuchFieldException ignored) {
                current = current.getSuperclass();
            }
        }
        return null;
    }

    private static void setIntField(Object target, String[] names, int value) {
        Class<?> cls = target.getClass();
        for (String name : names) {
            Field f = findField(cls, name);
            if (f != null) {
                try {
                    f.setAccessible(true);
                    f.setInt(target, value);
                    return;
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static void setStringField(Object target, String[] names, String value) {
        if (value == null) return;
        Class<?> cls = target.getClass();
        for (String name : names) {
            Field f = findField(cls, name);
            if (f != null) {
                try {
                    f.setAccessible(true);
                    f.set(target, value);
                    return;
                } catch (Throwable ignored) {
                }
            }
        }
    }

    public static void fixAttributionSourceInBundle(Object bundle) {
        if (bundle == null) return;
        try {
            Method keySetMethod = bundle.getClass().getMethod("keySet");
            @SuppressWarnings("unchecked")
            java.util.Set<String> keys = (java.util.Set<String>) keySetMethod.invoke(bundle);
            if (keys == null) return;
            Method getMethod = bundle.getClass().getMethod("get", String.class);
            for (String key : keys) {
                Object value = getMethod.invoke(bundle, key);
                if (value != null && value.getClass().getName().contains("AttributionSource")) {
                    fixAttributionSourceUid(value);
                }
            }
        } catch (Throwable t) {
            Slog.w(TAG, "Error fixing AttributionSource in Bundle: " + t.getMessage());
        }
    }

    public static Object createSafeAttributionSource() {
        try {
            Class<?> attributionSourceClass = Class.forName("android.content.AttributionSource");
            java.lang.reflect.Constructor<?> ctor =
                    attributionSourceClass.getDeclaredConstructor(int.class, String.class, String.class);
            ctor.setAccessible(true);
            Object source = ctor.newInstance(BlackBoxCore.getHostUid(), BlackBoxCore.getHostPkg(), null);
            fixAttributionSourceUid(source);
            return source;
        } catch (Throwable t) {
            Slog.w(TAG, "Error creating safe AttributionSource: " + t.getMessage());
            return null;
        }
    }
}
