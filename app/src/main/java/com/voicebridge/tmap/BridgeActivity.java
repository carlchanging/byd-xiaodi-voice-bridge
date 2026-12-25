package com.voicebridge.tmap;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 透明转发入口：
 * - 作为 LAUNCHER：小迪“打开地图”/点桌面图标时，直接打开已选中的地图；
 * - 接收 bydautomap:// / baidumap:// / geo: / amapuri:// 等导航链接，按所选目标转发。
 * 所有收到的 Intent 都会记录到 SharedPreferences 供设置页诊断，并打印到 logcat。
 */
public class BridgeActivity extends Activity {

    private static final String TAG = "VoiceBridge";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        handle(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handle(intent);
    }

    private void handle(Intent intent) {
        try {
            if (intent == null) return;
            Router.saveLastRequest(this, intent);

            String action = intent.getAction();
            Uri data = intent.getData();
            String target = Router.resolveTarget(this);
            Log.i(TAG, "handle action=" + action + " data=" + data
                    + " target=" + target + " extras=" + intent.getExtras());

            // 1) 桌面图标 / 小迪“打开地图”：MAIN 且没有 data，直接打开目标地图
            //    即使没在设置页点选过，resolveTarget 也会默认选腾讯车机版，绝不弹设置页
            if ((Intent.ACTION_MAIN.equals(action) || action == null) && data == null
                    && !hasNavigationExtras(intent)) {
                Router.openHome(this, target);
                return;
            }

            // 2) 带 URI 的导航/搜索请求
            if (data != null) {
                String scheme = data.getScheme() == null ? "" : data.getScheme().toLowerCase(Locale.ROOT);
                if ("bydautomap".equals(scheme)) {
                    handleBydAutoMap(data, intent, target);
                } else if ("baidumap".equals(scheme)) {
                    handleBaiduMap(data, intent, target);
                } else if ("geo".equals(scheme)) {
                    handleGeo(data, intent, target);
                } else if ("amapuri".equals(scheme) || "androidamap".equals(scheme)) {
                    handleAmap(data, intent, target);
                } else {
                    // 未知 scheme：若带名称/坐标仍尝试导航
                    dispatchNavigateFrom(intent, target);
                }
                return;
            }

            // 3) 无 URI 但 extras 里带了导航信息（小迪可能按包名 + extras 下发）
            dispatchNavigateFrom(intent, target);
        } catch (Throwable t) {
            Log.e(TAG, "handle error", t);
        } finally {
            finish();
            overridePendingTransition(0, 0);
        }
    }

    // ---------- 各 scheme ----------

    private void handleBydAutoMap(Uri data, Intent intent, String target) {
        String host = data.getHost() == null ? "" : data.getHost().toLowerCase(Locale.ROOT);
        if ("launch_go_home".equals(host) || "go_home".equals(host)) {
            Router.homeOrCompany(this, target, true);
        } else if ("launch_go_company".equals(host) || "go_company".equals(host)) {
            Router.homeOrCompany(this, target, false);
        } else {
            dispatchNavigateFrom(intent, target);
        }
    }

    private void handleBaiduMap(Uri data, Intent intent, String target) {
        String host = data.getHost() == null ? "" : data.getHost().toLowerCase(Locale.ROOT);
        String path = data.getPath() == null ? "" : data.getPath().toLowerCase(Locale.ROOT);
        // 回家/去公司：baidumap://map/navi/common?addr=home|company
        if (path.contains("/navi/common") || "navi/common".equals(host)) {
            String addr = pick(intent, data, "addr", "address", "destination");
            if ("home".equalsIgnoreCase(addr) || "company".equalsIgnoreCase(addr)) {
                Router.homeOrCompany(this, target, "home".equalsIgnoreCase(addr));
                return;
            }
        }
        String name = pick(intent, data,
                "query", "keyword", "address", "name", "dname", "destination_name", "poiname", "title");
        // 小迪导航实测：baidumap://map/direction?destination=name:XXX|latlng:lat,lng&coord_type=bd09ll
        // destination 也可能写成 location=lat,lng 或纯 destination=lat,lng
        String rawCoord = pick(intent, data,
                "destination", "location", "coord", "coordinate", "point", "dlat_dlon");

        String lat = null, lon = null;
        if (!TextUtils.isEmpty(rawCoord)) {
            // 各段格式：name:xxx / latlng:lat,lng / lat,lng / location:lat,lng / addr:xxx
            String[] parts = rawCoord.split("\\|");
            List<String> names = new ArrayList<>();
            for (String p : parts) {
                String t = p.trim();
                if (t.startsWith("name:")) {
                    names.add(t.substring(5));
                } else {
                    String coord = t;
                    // 剥离 latlng: / location: / latlng= 等前缀
                    int c = coord.toLowerCase(Locale.ROOT).indexOf(':');
                    if (c > 0) {
                        String prefix = coord.substring(0, c).toLowerCase(Locale.ROOT);
                        if (prefix.equals("latlng") || prefix.equals("location")
                                || prefix.equals("coord") || prefix.equals("coordinate")) {
                            coord = coord.substring(c + 1).trim();
                        }
                    }
                    if (isCoordPair(coord)) {
                        String[] xy = coord.split(",");
                        lat = xy[0].trim();
                        lon = xy[1].trim();
                    }
                }
            }
            if (TextUtils.isEmpty(name) && !names.isEmpty()) name = names.get(0);
        }
        // 也可能拆成独立字段
        if (!Router.isValidCoord(lat, lon)) {
            lat = pick(intent, data, "dlat", "lat", "latitude", "destlat", "tolat");
            lon = pick(intent, data, "dlon", "lng", "lon", "longitude", "destlon", "tolng");
        }
        if (Router.isValidCoord(lat, lon)) {
            // 依据 coord_type 决定是否 BD09→GCJ02：百度默认是 bd09ll，需要转换；
            // 若显式声明 gcj02/wgs84 则坐标已是 GCJ02，直接用，避免二次偏移。
            String coordType = pick(intent, data, "coord_type");
            boolean needConvert = TextUtils.isEmpty(coordType)
                    || coordType.toLowerCase(Locale.ROOT).startsWith("bd09");
            if (needConvert) {
                double[] gcj = Router.bd09ToGcj02(Double.parseDouble(lon), Double.parseDouble(lat));
                Router.navigate(this, target, name,
                        String.format(Locale.US, "%.6f", gcj[1]),
                        String.format(Locale.US, "%.6f", gcj[0]));
            } else {
                Router.navigate(this, target, name, lat, lon);
            }
        } else {
            Router.navigate(this, target, name, null, null);
        }
    }

    private void handleGeo(Uri data, Intent intent, String target) {
        String schemeSpecific = data.getSchemeSpecificPart();
        String lat = null, lon = null;
        if (!TextUtils.isEmpty(schemeSpecific)) {
            int comma = schemeSpecific.indexOf(',');
            if (comma > 0) {
                String a = schemeSpecific.substring(0, comma).trim();
                String b = schemeSpecific.substring(comma + 1).trim();
                int semi = b.indexOf(';');
                if (semi > 0) b = b.substring(0, semi);
                if (isCoordPair(a + "," + b)) {
                    lat = a;
                    lon = b;
                }
            }
        }
        String name = pick(intent, data, "q", "query", "dname", "name");
        Router.navigate(this, target, name, lat, lon);
    }

    private void handleAmap(Uri data, Intent intent, String target) {
        String name = pick(intent, data, "dname", "poiname", "name", "keywords", "query");
        String lat = pick(intent, data, "dlat", "lat", "latitude");
        String lon = pick(intent, data, "dlon", "lon", "lng", "longitude");
        Router.navigate(this, target, name, lat, lon);
    }

    /** 从 URI query 和 Intent extras 里综合提取目的地与坐标 */
    private void dispatchNavigateFrom(Intent intent, String target) {
        Uri data = intent.getData();
        String name = pick(intent, data,
                "dname", "name", "poiname", "poiName", "query", "keyword", "keywords",
                "destination_name", "address", "title", "searchKey");
        String lat = pick(intent, data,
                "dlat", "lat", "latitude", "poiLat", "destLat", "toLat", "endLat");
        String lon = pick(intent, data,
                "dlon", "lng", "lon", "longitude", "poiLon", "destLon", "toLng", "endLng", "endLon");

        // 若独立字段没取到，试试合并坐标字段
        if (!Router.isValidCoord(lat, lon)) {
            String raw = pick(intent, data, "location", "coord", "coordinate", "destination", "point", "to");
            if (isCoordPair(raw)) {
                String[] xy = raw.split(",");
                lat = xy[0].trim();
                lon = xy[1].trim();
            }
        }
        Router.navigate(this, target, name, lat, lon);
    }

    private boolean hasNavigationExtras(Intent intent) {
        Bundle b = intent.getExtras();
        if (b == null) return false;
        for (String k : new String[]{"dname", "name", "poiname", "poiName", "query", "keyword",
                "dlat", "lat", "dlon", "lng", "lon", "location", "destination", "protocol_type"}) {
            if (b.containsKey(k)) return true;
        }
        return false;
    }

    // ---------- 工具 ----------

    /** 先从 URI query 取，再从 Intent extras 取（兼容字符串/数字类型） */
    private static String pick(Intent intent, Uri data, String... keys) {
        for (String key : keys) {
            if (data != null) {
                try {
                    String v = data.getQueryParameter(key);
                    if (isUsable(v)) return v.trim();
                } catch (Throwable ignored) {
                }
            }
            Bundle b = intent.getExtras();
            if (b != null && b.containsKey(key)) {
                Object o = b.get(key);
                if (o != null) {
                    String v = String.valueOf(o);
                    if (isUsable(v)) return v.trim();
                }
            }
        }
        return null;
    }

    private static boolean isUsable(String v) {
        return !TextUtils.isEmpty(v) && !"null".equalsIgnoreCase(v) && !"0.0".equals(v);
    }

    private static boolean isCoordPair(String s) {
        if (s == null) return false;
        String[] xy = s.split(",");
        if (xy.length != 2) return false;
        try {
            double a = Double.parseDouble(xy[0].trim());
            double b = Double.parseDouble(xy[1].trim());
            return Math.abs(a) <= 90 && Math.abs(b) <= 180 && !(a == 0 && b == 0);
        } catch (Throwable t) {
            return false;
        }
    }
}
