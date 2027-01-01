package io.github.myyjh.photosamap;

import android.app.Activity;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.FrameLayout;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * Entry point for Google Photos 8.3.0.1035852144 on Android 17.
 *
 * The Maps SDK classes bundled with this Photos build are R8-obfuscated. The map object
 * is `bxbk`, its remote IGoogleMapDelegate proxy is `bxby`, MarkerOptions is `bxcl` and
 * Marker is `bxck`. Only the methods that are needed for read-only rendering are hooked.
 */
public final class HookEntry implements IXposedHookLoadPackage {
    private static final String TAG = "PhotosAMap";
    private static final String PKG = "com.google.android.apps.photos";
    private static final long TESTED_VERSION_CODE = 52801743L;
    private static final String OVERLAY_TAG = "photos_amap_overlay_v1";
    // Do not create a Handler in <clinit>: Vector loads legacy entry classes in framework
    // processes too, where the app main looper is not available yet.
    private static volatile Handler mainHandler;
    private static final boolean[] installed = {false};
    private static volatile boolean loggedAttach = false;
    private static volatile boolean loggedDetailAttach = false;

    private static Handler mainHandler() {
        Handler h = mainHandler;
        if (h == null) {
            synchronized (HookEntry.class) {
                h = mainHandler;
                if (h == null) {
                    mainHandler = h = new Handler(Looper.getMainLooper());
                }
            }
        }
        return h;
    }

    static void log(String message) {
        XposedBridge.log(TAG + ": " + message);
        try {
            android.util.Log.i(TAG, message);
        } catch (Throwable ignored) {}
    }

    @Override public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lp) {
        if (!PKG.equals(lp.packageName) || !PKG.equals(lp.processName)) return;
        if (installed[0]) return;
        installed[0] = true;
        try {
            log("loaded Google Photos process; targetVersionCode=" + TESTED_VERSION_CODE);
            final ClassLoader cl = lp.classLoader;
            final Class<?> bxby = XposedHelpers.findClass("bxby", cl);
            final Class<?> bxbk = XposedHelpers.findClass("bxbk", cl);
            final Class<?> bxcl = XposedHelpers.findClass("bxcl", cl);
            final Class<?> bxck = XposedHelpers.findClass("bxck", cl);
            final Class<?> bwcy = XposedHelpers.findClass("bwcy", cl);
            final Class<?> bxcf = XposedHelpers.findClass("bxcf", cl);
            final Class<?> latLng = XposedHelpers.findClass("com.google.android.gms.maps.model.LatLng", cl);
            log("map classes resolved: bxbk=" + bxbk.getName() + " bxck=" + bxck.getName());

            XposedBridge.hookAllConstructors(bxbk, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        if (param.args != null && param.args.length == 1
                                && param.args[0] != null && bxby.isInstance(param.args[0])) {
                            MapRegistry.MapState s = MapRegistry.onMap(param.thisObject);
                            log("GoogleMap wrapper created -> state@" + Integer.toHexString(System.identityHashCode(s)));
                        }
                    } catch (Throwable t) {
                        log("constructor hook: " + t);
                    }
                }
            });

            XposedHelpers.findAndHookMethod(bxbk, "b", bxcl, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        Object marker = param.getResult();
                        Object options = param.args == null || param.args.length == 0 ? null : param.args[0];
                        if (marker == null || options == null) return;
                        Object ll = XposedHelpers.getObjectField(options, "a");
                        if (ll == null) return;
                        double lat = XposedHelpers.getDoubleField(ll, "a");
                        double lng = XposedHelpers.getDoubleField(ll, "b");
                        Object descriptor = XposedHelpers.getObjectField(options, "q");
                        Bitmap icon = IconUtil.fromDescriptor(descriptor);
                        MapRegistry.MapState state = MapRegistry.stateFor(param.thisObject);
                        MapRegistry.addMarker(state, marker, lat, lng, icon);
                        if (!state.markerLogged) {
                            state.markerLogged = true;
                            log("first marker captured; state@" + Integer.toHexString(System.identityHashCode(state)));
                        }
                    } catch (Throwable t) {
                        log("addMarker hook: " + t);
                    }
                }
            });

            XposedHelpers.findAndHookMethod(bxbk, "c", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        MapRegistry.clear(MapRegistry.stateFor(param.thisObject));
                    } catch (Throwable t) {
                        log("clear hook: " + t);
                    }
                }
            });

            XposedHelpers.findAndHookMethod(bxbk, "m", int.class, int.class, int.class, int.class,
                    new XC_MethodHook() {
                        @Override protected void afterHookedMethod(MethodHookParam param) {
                            try {
                                MapRegistry.MapState s = MapRegistry.stateFor(param.thisObject);
                                s.padL = (Integer) param.args[0];
                                s.padT = (Integer) param.args[1];
                                s.padR = (Integer) param.args[2];
                                s.padB = (Integer) param.args[3];
                                s.touch();
                            } catch (Throwable ignored) {}
                        }
                    });

            XposedHelpers.findAndHookMethod(bxbk, "e", int.class, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    try {
                        MapRegistry.MapState s = MapRegistry.stateFor(param.thisObject);
                        int type = (Integer) param.args[0];
                        if (s.internalNoneCall) return;
                        if (s.mapType != type) log("map type -> " + type);
                        s.mapType = type;
                        s.touch();
                        if (type != 0) {
                            // Never let Google load its own basemap under our AMap canvas.
                            // 0 == GoogleMap.MAP_TYPE_NONE: camera and markers keep working,
                            // but the SDK displays no Google basemap tiles.
                            param.args[0] = 0;
                            if (!s.baseMapSuppressed) {
                                s.baseMapSuppressed = true;
                                log("Google basemap suppressed (MAP_TYPE_NONE), requested type=" + type);
                            }
                        }
                    } catch (Throwable ignored) {}
                }
            });

            XposedHelpers.findAndHookMethod(bxck, "d", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        MapRegistry.removeMarker(param.thisObject);
                    } catch (Throwable ignored) {}
                }
            });

            XposedHelpers.findAndHookMethod(bxck, "f", latLng, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        Object ll = param.args[0];
                        if (ll == null) return;
                        MapRegistry.moveMarker(param.thisObject,
                                XposedHelpers.getDoubleField(ll, "a"),
                                XposedHelpers.getDoubleField(ll, "b"));
                    } catch (Throwable ignored) {}
                }
            });

            XposedHelpers.findAndHookMethod(bxck, "j", bwcy, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        MapRegistry.updateIcon(param.thisObject,
                                IconUtil.fromDescriptor(param.args[0]));
                    } catch (Throwable ignored) {}
                }
            });

            // BitmapDescriptorFactory.fromBitmap(Bitmap): remember the local bitmap under the
            // returned BitmapDescriptor wrapper so our marker redraw can show the real thumbnail.
            XposedHelpers.findAndHookMethod(bxcf, "P", Bitmap.class, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        if (param.args != null && param.args.length == 1
                                && param.args[0] instanceof Bitmap && param.getResult() != null) {
                            IconUtil.register(param.getResult(), (Bitmap) param.args[0]);
                        }
                    } catch (Throwable ignored) {}
                }
            });

            // The photo details sheet uses the public com.google.android.gms.maps.MapView.
            // Its obfuscated callback is bxbq.a(bxbk). Wrap that callback so each public
            // MapView gets the MapState that belongs to it (two pages are pre-created).
            try {
                final Class<?> gmsMapView = XposedHelpers.findClass("com.google.android.gms.maps.MapView", cl);
                final Class<?> bxbq = XposedHelpers.findClass("bxbq", cl);
                XposedHelpers.findAndHookMethod(gmsMapView, "a", bxbq, new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam param) {
                        try {
                            if (param.args == null || param.args.length != 1) return;
                            Object callback = param.args[0];
                            if (callback == null || Proxy.isProxyClass(callback.getClass())) return;
                            param.args[0] = Proxy.newProxyInstance(bxbq.getClassLoader(),
                                    new Class<?>[]{bxbq}, new MapViewReadyHandler(param.thisObject, callback));
                        } catch (Throwable t) {
                            log("MapView callback wrap: " + t);
                        }
                    }
                });
                log("photo-detail MapView hook installed");
            } catch (Throwable t) {
                log("photo-detail MapView hook failed: " + t);
            }

            XposedHelpers.findAndHookMethod(Activity.class, "onResume", new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        Activity a = (Activity) param.thisObject;
                        scheduleScan(a);
                    } catch (Throwable t) {
                        log("onResume hook: " + t);
                    }
                }
            });
            log("hooks installed");
        } catch (Throwable t) {
            log("INSTALL FAILED: " + t + "\n" + android.util.Log.getStackTraceString(t));
        }
    }

    private static void scheduleScan(Activity activity) {
        final WeakReference<Activity> ref = new WeakReference<>(activity);
        long[] delays = {0L, 150L, 400L, 900L, 1800L, 3000L, 5000L};
        for (final long delay : delays) {
            mainHandler().postDelayed(new Runnable() {
                @Override public void run() {
                    Activity a = ref.get();
                    if (a == null || a.isFinishing() || a.isDestroyed()) return;
                    try {
                        attachToMap(a);
                    } catch (Throwable t) {
                        log("attach: " + t);
                    }
                }
            }, delay);
        }
    }

    private static void attachToMap(Activity activity) {
        attachExploreMap(activity);
        attachPhotoDetailMaps(activity);
    }

    private static void attachExploreMap(Activity activity) {
        int mapId = activity.getResources().getIdentifier("map", "id", PKG);
        if (mapId == 0) return;
        View mapRoot = activity.findViewById(mapId);
        if (mapRoot == null) return;
        TextureView renderer = findMapTexture(mapRoot, 0);
        if (renderer == null) return;
        ViewParent vp = renderer.getParent();
        if (!(vp instanceof ViewGroup)) return;
        ViewGroup parent = (ViewGroup) vp;
        MapOverlay overlay = null;
        for (int i = 0; i < parent.getChildCount(); i++) {
            View c = parent.getChildAt(i);
            if (c instanceof MapOverlay) {
                overlay = (MapOverlay) c;
                break;
            }
        }
        if (overlay == null) {
            overlay = new MapOverlay(parent.getContext(), true);
            overlay.setTag(OVERLAY_TAG);
            parent.addView(overlay, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            if (!loggedAttach) {
                loggedAttach = true;
                log("AMap overlay attached: renderer=" + renderer.getClass().getName()
                        + " parent=" + parent.getClass().getName()
                        + " size=" + parent.getWidth() + "x" + parent.getHeight());
            }
        }
        overlay.wake();
    }

    private static void attachPhotoDetailMaps(Activity activity) {
        List<View> views = new ArrayList<>();
        collectPublicMapViews(activity.getWindow().getDecorView(), views, 0);
        for (View v : views) {
            MapRegistry.MapState state = MapRegistry.stateForMapView(v);
            if (state != null) attachMapViewOverlay(v, state);
        }
    }

    private static void collectPublicMapViews(View v, List<View> out, int depth) {
        if (depth > 30) return;
        if ("com.google.android.gms.maps.MapView".equals(v.getClass().getName())) {
            out.add(v);
            return;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                collectPublicMapViews(g.getChildAt(i), out, depth + 1);
            }
        }
    }

    /** Adds one AMap canvas inside the public MapView that already got its GMS callback. */
    private static void attachMapViewOverlay(Object mapViewObject, MapRegistry.MapState state) {
        if (state == null || !(mapViewObject instanceof ViewGroup)) return;
        ViewGroup mapView = (ViewGroup) mapViewObject;
        MapOverlay overlay = null;
        for (int i = 0; i < mapView.getChildCount(); i++) {
            View c = mapView.getChildAt(i);
            if (c instanceof MapOverlay) {
                overlay = (MapOverlay) c;
                break;
            }
        }
        if (overlay == null) {
            overlay = new MapOverlay(mapView.getContext(), false);
            overlay.setTag(OVERLAY_TAG);
            mapView.addView(overlay, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            if (!loggedDetailAttach) {
                loggedDetailAttach = true;
                log("photo-detail AMap overlay attached: " + mapView.getWidth() + "x" + mapView.getHeight());
            }
        }
        overlay.bind(state);
    }

    /** Proxy for bxbq.a(bxbk) which keeps the association between MapView and map state. */
    private static final class MapViewReadyHandler implements InvocationHandler {
        private final Object mapView;
        private final Object original;

        MapViewReadyHandler(Object mapView, Object original) {
            this.mapView = mapView;
            this.original = original;
        }

        @Override public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            if (method.getDeclaringClass() == Object.class) {
                if ("equals".equals(method.getName())) return proxy == args[0];
                if ("hashCode".equals(method.getName())) return System.identityHashCode(proxy);
                if ("toString".equals(method.getName())) return "PhotosAMapMapReady(" + original + ")";
            }
            final MapRegistry.MapState state;
            if ("a".equals(method.getName()) && args != null && args.length == 1 && args[0] != null) {
                state = MapRegistry.stateFor(args[0]);
                MapRegistry.bindMapView(mapView, state);
            } else {
                state = null;
            }
            try {
                return method.invoke(original, args);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            } finally {
                if (state != null) {
                    Runnable attach = new Runnable() {
                        @Override public void run() {
                            try {
                                attachMapViewOverlay(mapView, state);
                            } catch (Throwable t) {
                                log("photo-detail attach: " + t);
                            }
                        }
                    };
                    if (Looper.myLooper() == Looper.getMainLooper()) attach.run();
                    else mainHandler().post(attach);
                }
            }
        }
    }

    private static TextureView findMapTexture(View v, int depth) {
        if (depth > 12) return null;
        if (v instanceof TextureView) {
            String cn = v.getClass().getName();
            if (cn.startsWith("m140.") || cn.startsWith("com.google.maps.")
                    || cn.startsWith("com.google.android.gms.maps.") || cn.equals("android.view.TextureView")) {
                return (TextureView) v;
            }
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                TextureView t = findMapTexture(g.getChildAt(i), depth + 1);
                if (t != null) return t;
            }
        }
        return null;
    }
}
