package com.voicebridge.tmap;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 设置页：列出车机上已安装的地图类应用，选一个作为“实际调用的地图”。
 * 小迪/系统发来的导航链接由 BridgeActivity 转发到这里选中的地图。
 */
public class SettingsActivity extends Activity {

    private final List<String> pkgs = new ArrayList<>();
    private final List<String> names = new ArrayList<>();
    private ListView listView;
    private TextView currentView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setTitle("语音桥设置");
        String ver;
        try {
            ver = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            ver = "?";
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        root.setPadding(pad, pad, pad, pad);

        TextView verView = new TextView(this);
        verView.setText("语音桥 v" + ver + "  ·  包名 com.baidu.BaiduMap（伪装）");
        verView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        verView.setTextColor(Color.parseColor("#888888"));
        root.addView(verView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView tip = new TextView(this);
        tip.setText("小迪或系统发来的导航请求，会转发到下面选中的地图应用：");
        tip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        tip.setTextColor(Color.parseColor("#333333"));
        root.addView(tip, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        currentView = new TextView(this);
        currentView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        currentView.setTextColor(Color.parseColor("#666666"));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        lp.bottomMargin = dp(8);
        root.addView(currentView, lp);

        // 诊断区：显示最近一次小迪/系统发来的原始指令，便于排查参数问题
        TextView diagTitle = new TextView(this);
        diagTitle.setText("最近一次收到的语音指令（诊断）：");
        diagTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        diagTitle.setTextColor(Color.parseColor("#333333"));
        root.addView(diagTitle, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final TextView diagView = new TextView(this);
        diagView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        diagView.setTextColor(Color.parseColor("#444444"));
        diagView.setBackgroundColor(Color.parseColor("#F5F5F5"));
        diagView.setPadding(dp(8), dp(8), dp(8), dp(8));
        String last = Router.getLastRequest(this);
        diagView.setText(TextUtils.isEmpty(last) ? "（暂无记录，先对小迪说一句“导航去XX”）" : last);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(110));
        dlp.topMargin = dp(4);
        dlp.bottomMargin = dp(8);
        root.addView(diagView, dlp);

        loadApps();

        listView = new ListView(this);
        listView.setChoiceMode(ListView.CHOICE_MODE_SINGLE);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_list_item_single_choice, names);
        listView.setAdapter(adapter);
        listView.setDivider(null);
        root.addView(listView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        int checked = pkgs.indexOf(Router.resolveTarget(this));
        if (checked >= 0) listView.setItemChecked(checked, true);

        listView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                if (position < 0 || position >= pkgs.size()) return;
                Router.setSelectedTarget(SettingsActivity.this, pkgs.get(position));
                updateCurrent();
                Toast.makeText(SettingsActivity.this,
                        "已选择：" + names.get(position), Toast.LENGTH_SHORT).show();
            }
        });

        Button open = new Button(this);
        open.setText("打开所选地图");
        open.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Router.openHome(SettingsActivity.this, Router.resolveTarget(SettingsActivity.this));
            }
        });
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(12);
        root.addView(open, blp);

        setContentView(root);
        updateCurrent();
    }

    private void updateCurrent() {
        String target = Router.resolveTarget(this);
        int idx = pkgs.indexOf(target);
        if (idx >= 0) {
            currentView.setText("当前转发目标：" + names.get(idx) + "\n(" + pkgs.get(idx) + ")");
            listView.setItemChecked(idx, true);
        } else {
            currentView.setText("当前转发目标：" + target + "（未安装或未选择，请从下面选择）");
        }
    }

    private void loadApps() {
        Map<String, String> found = new LinkedHashMap<>();
        PackageManager pm = getPackageManager();
        String self = getPackageName();

        String[][] known = {
                {Router.PKG_TMAP_CAR, "腾讯智驾地图（车机版）"},
                {Router.PKG_TMAP_PHONE, "腾讯地图（手机版）"},
                {Router.PKG_AMAP, "高德地图"},
                {Router.PKG_BAIDU_CAR, "百度地图车机版"},
                {Router.PKG_BYD_AMAP, "BYD 定制高德（DiLink 4.0）"},
                {Router.PKG_BYD_LAUNCHERMAP, "BYD 定制高德（DiLink 5.0）"},
        };
        for (String[] k : known) {
            if (self.equals(k[0])) continue;
            if (Router.isInstalled(this, k[0])) {
                found.put(k[0], k[1] + "  ·  " + k[0]);
            }
        }

        // 兜底：通过 geo: 意图再找一遍其他地图应用
        try {
            Intent geo = new Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=test"));
            List<ResolveInfo> ris = pm.queryIntentActivities(geo, 0);
            for (ResolveInfo ri : ris) {
                if (ri.activityInfo == null) continue;
                String p = ri.activityInfo.packageName;
                if (self.equals(p) || found.containsKey(p)) continue;
                String label = String.valueOf(ri.loadLabel(pm));
                found.put(p, label + "  ·  " + p);
            }
        } catch (Throwable ignored) {
        }

        pkgs.clear();
        names.clear();
        for (Map.Entry<String, String> e : found.entrySet()) {
            pkgs.add(e.getKey());
            names.add(e.getValue());
        }
        if (pkgs.isEmpty()) {
            names.add("（未发现已安装的地图应用）");
        }
    }

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }
}
