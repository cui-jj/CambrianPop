package com.doubao.cambrian;

import java.lang.reflect.Method;

/** 用反射调 Xposed API，避免编译期桩与运行时实现的返回类型不一致 */
public class Xp {
    private static Class<?> helpers;
    private static Method mHookStr, mHookCls, mCall, mGetObj, mGetInt, mFindClass;

    private static Class<?> H() throws Exception {
        if (helpers == null) helpers = Class.forName("de.robv.android.xposed.XposedHelpers");
        return helpers;
    }

    public static void hook(String className, ClassLoader cl, String method, Object... tail) {
        Class<?> c = findClass(className, cl);
        if (c == null) {
            try { c = Class.forName(className, false, cl); } catch (Throwable ignored) {}
        }
        if (c == null) {
            de.robv.android.xposed.XposedBridge.log("[CBPOP] class not found " + className);
            return;
        }
        hook(c, method, tail);
    }

    public static void hook(Class<?> clazz, String method, Object... tail) {
        try {
            if (mHookCls == null) mHookCls = H().getMethod("findAndHookMethod",
                    Class.class, String.class, Object[].class);
            mHookCls.invoke(null, clazz, method, tail);
        } catch (Throwable t) {
            Throwable c = t.getCause() != null ? t.getCause() : t;
            de.robv.android.xposed.XposedBridge.log("[CBPOP] hook fail " + clazz + "." + method + " : " + c);
        }
    }

    private static Method mHookMethod;

    public static void hookMethod(java.lang.reflect.Member m, de.robv.android.xposed.XC_MethodHook cb) {
        try {
            if (mHookMethod == null) {
                Class<?> br = Class.forName("de.robv.android.xposed.XposedBridge");
                mHookMethod = br.getMethod("hookMethod", java.lang.reflect.Member.class,
                        Class.forName("de.robv.android.xposed.XC_MethodHook"));
            }
            mHookMethod.invoke(null, m, cb);
        } catch (Throwable t) {
            Throwable c = t.getCause() != null ? t.getCause() : t;
            de.robv.android.xposed.XposedBridge.log("[CBPOP] hookMethod fail " + m + " : " + c);
        }
    }

    public static Class<?> findClass(String name, ClassLoader cl) {
        try {
            if (mFindClass == null) mFindClass = H().getMethod("findClass", String.class, ClassLoader.class);
            return (Class<?>) mFindClass.invoke(null, name, cl);
        } catch (Throwable t) { return null; }
    }

    public static Object call(Object obj, String name, Object... args) {
        try {
            if (mCall == null) mCall = H().getMethod("callMethod", Object.class, String.class, Object[].class);
            return mCall.invoke(null, obj, name, args);
        } catch (Throwable t) { return null; }
    }

    public static Object getObj(Object obj, String field) {
        try {
            if (mGetObj == null) mGetObj = H().getMethod("getObjectField", Object.class, String.class);
            return mGetObj.invoke(null, obj, field);
        } catch (Throwable t) { return null; }
    }

    public static int getInt(Object obj, String field) {
        try {
            if (mGetInt == null) mGetInt = H().getMethod("getIntField", Object.class, String.class);
            Object r = mGetInt.invoke(null, obj, field);
            return r instanceof Integer ? (Integer) r : -1;
        } catch (Throwable t) { return -1; }
    }
}