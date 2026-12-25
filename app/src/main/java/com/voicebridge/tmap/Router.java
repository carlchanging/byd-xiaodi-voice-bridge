package com.voicebridge.tmap;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.Log;

import java.util.Locale;

/**
 * 转发核心：把“导航/回家/搜索/打开地图”请求按用户选择的目标地图应用转发出去。
 * 默认目标：腾讯智驾地图（com.tencent.wecarnavi），可在 SettingsActivity 里改。
 */
final class Router {

    private static final String TAG = "VoiceBridge";

    static final String PKG_TMAP_CAR = "com.tencent.wecarnavi";
    static final String PKG_TMAP_PHONE = "com.tencent.map";
    static final String PKG_AMAP = "com.autonavi.minimap";
    static final String PKG_BAIDU_CAR = "com.baidu.naviauto";
    static final String PKG_BAIDU_PHONE = "com.baidu.BaiduMap";
    static final String PKG_BYD_AMAP = "com.byd.automap";
    static final String PKG_BYD_LAUNCHERMAP = "com.byd.launchermap";

    private static final String PREFS = "bridge";
    private static final String KEY_TARGET = "target_pkg";
    private static final String KEY_LAST_REQ = "last_request";

    private Router() {
    }

    static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** 记录最后一次收到的指令，供设置页诊断“小迪到底发了什么” */
    static void saveLastRequest(Context ctx, Intent intent) {
        try {
            StringBuilder sb = new StringBuilder();
            sb.append("action=").append(intent.getAction()).append('\n');
            sb.append("data=").append(intent.getData()).append('\n');
            Bundle b = intent.getExtras();
            if (b != null) {
                for (String k : b.keySet()) {
                    sb.append("extra ").append(k).append('=').append(b.get(k)).append('\n');
                }
            }
            sb.append("time=").append(java.text.SimpleDateFormat
                    .getDateTimeInstance().format(new java.util.Date()));
            prefs(ctx).edit().putString(KEY_LAST_REQ, sb.toString()).apply();
        } catch (Throwable t) {
            Log.w(TAG, "saveLastRequest error", t);
        }
    }

    static String getLastRequest(Context ctx) {
        return prefs(ctx).getString(KEY_LAST_REQ, "");
    }

    static String getSelectedTarget(Context ctx) {
        return prefs(ctx).getString(KEY_TARGET, "");
    }

    static void setSelectedTarget(Context ctx, String pkg) {
        prefs(ctx).edit().putString(KEY_TARGET, pkg == null ? "" : pkg).commit();
    }

    static String resolveTarget(Context ctx) {
        String p = getSelectedTarget(ctx);
        if (!TextUtils.isEmpty(p)) return p;
        if (isInstalled(ctx, PKG_TMAP_CAR)) return PKG_TMAP_CAR;
        if (isInstalled(ctx, PKG_TMAP_PHONE)) return PKG_TMAP_PHONE;
        return PKG_TMAP_CAR;
    }

    static boolean isInstalled(Context ctx, String pkg) {
        try {
            ctx.getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    // ---------- 导航（带坐标或只有名称） ----------

    static void navigate(Context ctx, String target, String name, String lat, String lon) {
        Log.i(TAG, "navigate target=" + target + " name=" + name + " lat=" + lat + " lon=" + lon);
        boolean hasCoord = isValidCoord(lat, lon);
        try {
            if (PKG_TMAP_CAR.equals(target)) {
                if (hasCoord && startTmapRouteplan(ctx, name, lat, lon)) return;
                if (!TextUtils.isEmpty(name)) {
                    // 只有名称无坐标：腾讯 9.13 的 KEY_TYPE=3000 只是关键字搜索（不导航），
                    // 先尝试带 to 的 routeplan 让腾讯自己算路，失败再退回搜索广播。
                    if (startView(ctx, "qqmap://wecarmap/routeplan?to=" + enc(name), PKG_TMAP_CAR)) return;
                    tmapBroadcastSearch(ctx, name);
                    return;
                }
            } else if (PKG_TMAP_PHONE.equals(target)) {
                if (hasCoord) {
                    String uri = "qqmap://map/routeplan?type=drive&to=" + enc(name) + "&tocoord=" + lat + "," + lon + "&referer=voicebridge";
                    if (startView(ctx, uri, target)) return;
                }
                if (!TextUtils.isEmpty(name)) {
                    if (startView(ctx, "qqmap://map/routeplan?type=drive&to=" + enc(name) + "&referer=voicebridge", target)) return;
                    if (startView(ctx, "qqmap://map/search?keyword=" + enc(name) + "&referer=voicebridge", target)) return;
                }
            } else if (PKG_AMAP.equals(target)) {
                if (hasCoord) {
                    String uri = "amapuri://route/plan/?sourceApplication=voicebridge&dlat=" + lat + "&dlon=" + lon + "&dname=" + enc(name) + "&dev=0&t=0";
                    if (startView(ctx, uri, target)) return;
                }
                if (!TextUtils.isEmpty(name)) {
                    if (startView(ctx, "amapuri://poi/search?keywords=" + enc(name) + "&sourceApplication=voicebridge", target)) return;
                }
            } else if (PKG_BAIDU_CAR.equals(target) || PKG_BAIDU_PHONE.equals(target)) {
                if (hasCoord) {
                    double[] bd = gcj02ToBd09(Double.parseDouble(lon), Double.parseDouble(lat));
                    String loc = String.format(Locale.US, "%.6f,%.6f", bd[1], bd[0]);
                    String uri = "baidumap://map/navi?location=" + loc + "&query=" + enc(name) + "&coord_type=bd09ll&src=voicebridge";
                    if (startView(ctx, uri, target)) return;
                }
                if (!TextUtils.isEmpty(name)) {
                    if (startView(ctx, "baidumap://map/place/search?query=" + enc(name) + "&src=voicebridge", target)) return;
                }
            } else if (PKG_BYD_AMAP.equals(target) || PKG_BYD_LAUNCHERMAP.equals(target)) {
                if (hasCoord && startBydEmptyJump(ctx, target, name, lat, lon, null)) return;
                if (!TextUtils.isEmpty(name) && startBydEmptyJump(ctx, target, name, null, null, null)) return;
            }
            // 兜底
            openHome(ctx, target);
        } catch (Throwable t) {
            Log.e(TAG, "navigate error", t);
            openHome(ctx, target);
        }
    }

    // ---------- 回家 / 去公司 ----------

    static void homeOrCompany(Context ctx, String target, boolean home) {
        Log.i(TAG, "homeOrCompany target=" + target + " home=" + home);
        try {
            if (PKG_TMAP_CAR.equals(target)) {
                // 腾讯 9.13：KEY_TYPE=1004，EXTRA_OPERA int 0=回家，非 0=去公司
                Intent i = new Intent("WECARNAVIAUTO_STANDARD_BROADCAST_RECV");
                i.setPackage(PKG_TMAP_CAR);
                i.putExtra("KEY_TYPE", 1004);
                i.putExtra("EXTRA_OPERA", home ? 0 : 1);
                i.putExtra("TAG", "voicebridge-" + System.currentTimeMillis());
                i.putExtra("NEED_FEEDBACK", 1);
                i.addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES);
                ctx.sendBroadcast(i);
                return;
            } else if (PKG_BAIDU_CAR.equals(target) || PKG_BAIDU_PHONE.equals(target)) {
                String uri = "baidumap://map/navi/common?addr=" + (home ? "home" : "company") + "&src=voicebridge";
                if (startView(ctx, uri, target)) return;
            } else if (PKG_BYD_AMAP.equals(target) || PKG_BYD_LAUNCHERMAP.equals(target)) {
                if (startBydEmptyJump(ctx, target, home ? "家" : "公司", null, null, home ? "voice_type_go_home" : "voice_type_go_company")) return;
            }
            // 高德 / 腾讯手机版等没有“回家/去公司”深链：退化为打开地图
            openHome(ctx, target);
        } catch (Throwable t) {
            Log.e(TAG, "homeOrCompany error", t);
        }
    }

    // ---------- 打开地图 ----------

    static void openHome(Context ctx, String target) {
        try {
            Intent i = ctx.getPackageManager().getLaunchIntentForPackage(target);
            if (i != null) {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(i);
                Log.i(TAG, "openHome " + target);
            } else {
                Log.w(TAG, "openHome: not installed " + target);
            }
        } catch (Throwable t) {
            Log.w(TAG, "openHome error", t);
        }
    }

    // ---------- 腾讯智驾地图专属 ----------

    private static boolean startTmapRouteplan(Context ctx, String name, String lat, String lon) {
        String uri = "qqmap://wecarmap/routeplan?to=" + enc(name) + "&tocoord=" + lat + "," + lon;
        return startView(ctx, uri, PKG_TMAP_CAR);
    }

    private static void tmapBroadcastSearch(Context ctx, String keyword) {
        Intent i = new Intent("WECARNAVIAUTO_STANDARD_BROADCAST_RECV");
        i.setPackage(PKG_TMAP_CAR);
        i.putExtra("KEY_TYPE", 3000);
        i.putExtra("KEYWORD", keyword);
        i.putExtra("MAXCOUNT", 5);
        i.putExtra("TAG", "voicebridge-" + System.currentTimeMillis());
        i.putExtra("NEED_FEEDBACK", 1);
        i.addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES);
        ctx.sendBroadcast(i);
        Log.i(TAG, "tmap broadcast search keyword=" + keyword);
    }

    // ---------- BYD 定制高德（DiLink 4.0 / 5.0） ----------

    private static boolean startBydEmptyJump(Context ctx, String targetPkg, String name, String lat, String lon, String voiceOp) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setComponent(new ComponentName(targetPkg, "com.byd.automap.activity.EmptyJumpActivity"));
            i.putExtra("protocol_type", "protocol_type_start_navi");
            i.putExtra("poiName", name == null ? "" : name);
            if (lat != null) i.putExtra("lat", lat);
            if (lon != null) i.putExtra("lng", lon);
            if (voiceOp != null) i.putExtra("voice_operation_type", voiceOp);
            i.putExtra("start_from", "voice");
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            Log.i(TAG, "byd EmptyJump " + targetPkg);
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "byd EmptyJump failed: " + t);
            return false;
        }
    }

    // ---------- 工具 ----------

    private static boolean startView(Context ctx, String uri, String targetPkg) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(uri));
            i.setPackage(targetPkg);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            Log.i(TAG, "startView " + targetPkg + " " + uri);
            return true;
        } catch (ActivityNotFoundException e) {
            Log.w(TAG, "startView not handled: " + targetPkg + " " + uri);
            return false;
        } catch (Throwable t) {
            Log.w(TAG, "startView error", t);
            return false;
        }
    }

    private static String enc(String s) {
        return s == null ? "" : Uri.encode(s);
    }

    static boolean isValidCoord(String lat, String lon) {
        if (lat == null || lon == null) return false;
        try {
            double a = Double.parseDouble(lat);
            double b = Double.parseDouble(lon);
            if (Double.isNaN(a) || Double.isNaN(b)) return false;
            if (a == 0 && b == 0) return false;
            return Math.abs(a) <= 90 && Math.abs(b) <= 180;
        } catch (Throwable t) {
            return false;
        }
    }

    /** BD09 -> GCJ02 近似换算 */
    static double[] bd09ToGcj02(double bdLon, double bdLat) {
        double x = bdLon - 0.0065;
        double y = bdLat - 0.006;
        double z = Math.sqrt(x * x + y * y) - 0.00002 * Math.sin(y * Math.PI * 3000.0 / 180.0);
        double theta = Math.atan2(y, x) - 0.000003 * Math.cos(x * Math.PI * 3000.0 / 180.0);
        return new double[]{z * Math.cos(theta), z * Math.sin(theta)};
    }

    /** GCJ02 -> BD09 近似换算 */
    static double[] gcj02ToBd09(double ggLon, double ggLat) {
        double x = ggLon, y = ggLat;
        double z = Math.sqrt(x * x + y * y) + 0.00002 * Math.sin(y * Math.PI * 3000.0 / 180.0);
        double theta = Math.atan2(y, x) + 0.000003 * Math.cos(x * Math.PI * 3000.0 / 180.0);
        return new double[]{z * Math.cos(theta) + 0.0065, z * Math.sin(theta) + 0.006};
    }
}
