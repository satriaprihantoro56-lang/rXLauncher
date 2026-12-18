package top.niunaijun.blackbox.fake.service;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.os.Build;

import java.lang.reflect.Method;

import black.android.net.BRIConnectivityManagerStub;
import black.android.os.BRServiceManager;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.hook.MethodHook;
import top.niunaijun.blackbox.fake.hook.ProxyMethod;
import top.niunaijun.blackbox.fake.hook.ScanClass;
import top.niunaijun.blackbox.utils.Slog;


@ScanClass(VpnCommonProxy.class)
public class IConnectivityManagerProxy extends BinderInvocationStub {
    public static final String TAG = "IConnectivityManagerProxy";

    public IConnectivityManagerProxy() {
        super(BRServiceManager.get().getService(Context.CONNECTIVITY_SERVICE));
    }

    @Override
    protected Object getWho() {
        return BRIConnectivityManagerStub.get().asInterface(
                BRServiceManager.get().getService(Context.CONNECTIVITY_SERVICE));
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService(Context.CONNECTIVITY_SERVICE);
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }

    private static NetworkInfo createFallbackWifiInfo() {
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                NetworkInfo info = new NetworkInfo(ConnectivityManager.TYPE_WIFI, 0, "WIFI", "");
                info.setDetailedState(NetworkInfo.DetailedState.CONNECTED, null, null);
                return info;
            }
            java.lang.reflect.Constructor<NetworkInfo> c = NetworkInfo.class.getDeclaredConstructor(
                    int.class, int.class, String.class, String.class);
            c.setAccessible(true);
            NetworkInfo info = c.newInstance(ConnectivityManager.TYPE_WIFI, 0, "WIFI", "");
            Method m = NetworkInfo.class.getDeclaredMethod("setDetailedState",
                    NetworkInfo.DetailedState.class, String.class, String.class);
            m.setAccessible(true);
            m.invoke(info, NetworkInfo.DetailedState.CONNECTED, null, null);
            return info;
        } catch (Throwable t) {
            Slog.w(TAG, "createFallbackWifiInfo failed: " + t.getMessage());
        }
        return null;
    }

    /** Forward real ConnectivityManager calls; avoid fake Network(1) and hardcoded DNS. */
    @ProxyMethod("getActiveNetwork")
    public static class GetActiveNetwork extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                return method.invoke(who, args);
            } catch (Throwable t) {
                Slog.w(TAG, "getActiveNetwork failed: " + t.getMessage());
                return null;
            }
        }
    }

    @ProxyMethod("getAllNetworks")
    public static class GetAllNetworks extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                return method.invoke(who, args);
            } catch (Throwable t) {
                Slog.w(TAG, "getAllNetworks failed: " + t.getMessage());
                return null;
            }
        }
    }

    @ProxyMethod("getNetworkCapabilities")
    public static class GetNetworkCapabilities extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                return method.invoke(who, args);
            } catch (Throwable t) {
                Slog.w(TAG, "getNetworkCapabilities failed: " + t.getMessage());
                return null;
            }
        }
    }

    @ProxyMethod("getLinkProperties")
    public static class GetLinkProperties extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                return method.invoke(who, args);
            } catch (Throwable t) {
                Slog.w(TAG, "getLinkProperties failed: " + t.getMessage());
                return null;
            }
        }
    }

    @ProxyMethod("getActiveNetworkInfo")
    public static class GetActiveNetworkInfo extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                return method.invoke(who, args);
            } catch (Throwable t) {
                Slog.w(TAG, "getActiveNetworkInfo failed: " + t.getMessage());
                return createFallbackWifiInfo();
            }
        }
    }

    @ProxyMethod("getNetworkInfoForUid")
    public static class GetNetworkInfoForUid extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                Object result = method.invoke(who, args);
                if (result != null) {
                    return result;
                }
            } catch (Throwable t) {
                Slog.w(TAG, "getNetworkInfoForUid failed: " + t.getMessage());
            }
            return createFallbackWifiInfo();
        }
    }

    @ProxyMethod("getActiveNetworkInfoForUid")
    public static class GetActiveNetworkInfoForUid extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                return method.invoke(who, args);
            } catch (Throwable t) {
                Slog.w(TAG, "getActiveNetworkInfoForUid failed: " + t.getMessage());
                try {
                    Method m = who.getClass().getMethod("getActiveNetworkInfo");
                    return m.invoke(who);
                } catch (Throwable ignored) {
                    return createFallbackWifiInfo();
                }
            }
        }
    }

    /** Covers getNetworkInfo(int), getNetworkInfo(String) and getNetworkInfo(Network) overloads. */
    @ProxyMethod("getNetworkInfo")
    public static class GetNetworkInfo extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                Object result = method.invoke(who, args);
                if (result != null) {
                    return result;
                }
            } catch (Throwable t) {
                Slog.w(TAG, "getNetworkInfo failed: " + t.getMessage());
            }
            return createFallbackWifiInfo();
        }
    }

    @ProxyMethod("getAllNetworkInfo")
    public static class GetAllNetworkInfo extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                return method.invoke(who, args);
            } catch (Throwable t) {
                Slog.w(TAG, "getAllNetworkInfo failed: " + t.getMessage());
                return new NetworkInfo[0];
            }
        }
    }

    @ProxyMethod("getDnsServers")
    public static class GetDnsServers extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("getPrivateDnsServerName")
    public static class GetPrivateDnsServerName extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("isPrivateDnsActive")
    public static class IsPrivateDnsActive extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("isNetworkValidated")
    public static class IsNetworkValidated extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("isActiveNetworkMetered")
    public static class IsActiveNetworkMetered extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                return method.invoke(who, args);
            } catch (Throwable t) {
                Slog.w(TAG, "isActiveNetworkMetered failed: " + t.getMessage());
                return false;
            }
        }
    }

    @ProxyMethod("getNetworkForType")
    public static class GetNetworkForType extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                return method.invoke(who, args);
            } catch (Throwable t) {
                Slog.w(TAG, "getNetworkForType failed: " + t.getMessage());
                return null;
            }
        }
    }

    @ProxyMethod("requestNetwork")
    public static class RequestNetwork extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("registerNetworkCallback")
    public static class RegisterNetworkCallback extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                return method.invoke(who, args);
            } catch (Throwable t) {
                Slog.w(TAG, "registerNetworkCallback failed: " + t.getMessage());
                Class<?> rt = method.getReturnType();
                if (rt == int.class || rt == Integer.class) {
                    return 0;
                }
                return null;
            }
        }
    }

    @ProxyMethod("registerDefaultNetworkCallback")
    public static class RegisterDefaultNetworkCallback extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("unregisterNetworkCallback")
    public static class UnregisterNetworkCallback extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            return method.invoke(who, args);
        }
    }

    @ProxyMethod("addDefaultNetworkActiveListener")
    public static class AddDefaultNetworkActiveListener extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                return method.invoke(who, args);
            } catch (Throwable t) {
                Slog.w(TAG, "addDefaultNetworkActiveListener failed: " + t.getMessage());
                return null;
            }
        }
    }

    @ProxyMethod("removeDefaultNetworkActiveListener")
    public static class RemoveDefaultNetworkActiveListener extends MethodHook {
        @Override
        protected Object hook(Object who, Method method, Object[] args) throws Throwable {
            try {
                return method.invoke(who, args);
            } catch (Throwable t) {
                Slog.w(TAG, "removeDefaultNetworkActiveListener failed: " + t.getMessage());
                return null;
            }
        }
    }
}
