package com.gubhost.arachnepet;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.InputStream;

public class MainActivity extends Activity {

    private TextView statusText;
    private Button toggleButton;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(24), dp(36), dp(24), dp(24));
        root.setBackgroundColor(Color.rgb(26, 18, 40));

        TextView title = new TextView(this);
        title.setText("aipet");
        title.setTextSize(28);
        title.setTextColor(Color.rgb(242, 238, 252));
        root.addView(title);

        TextView desc = new TextView(this);
        desc.setText("蜘蛛女英雄 Arachne 住进你的手机桌面啦，还能 AI 聊天。\n"
                + "无广告；不填 API Key 时纯本地运行，填了也只把对话发往你填的接口。\n\n"
                + "玩法：\n"
                + "· 拖动她可以移动位置，双指捏合缩放\n"
                + "· 点她会说话、换表情\n"
                + "· 右侧按钮：聊（AI 对话）/ 衣（换装 7 套）/ 表（表情）/ 半（半身）"
                + " / 放大 / 缩小 / 模（模型管理）/ 设（AI 与人设设置）/ 关闭\n"
                + "· AI 聊天：点「设」选服务商、填 API Key 和模型名，还能编辑多个人设；"
                + "回复会带表情和嘴部动作，可开语音朗读\n"
                + "· 添加自己的 Live2D 模型：点下方按钮或桌宠里「模 → 添加模型」，"
                + "选含 .model3.json 的 zip 包即可，只存本机\n"
                + "· 位置、大小、服装、模型和对话记忆会自动记住");
        desc.setTextSize(15);
        desc.setTextColor(Color.rgb(200, 190, 220));
        desc.setPadding(0, dp(14), 0, dp(18));
        root.addView(desc);

        statusText = new TextView(this);
        statusText.setTextSize(14);
        statusText.setTextColor(Color.rgb(180, 140, 255));
        statusText.setPadding(0, 0, 0, dp(14));
        root.addView(statusText);

        Button permButton = makeButton("① 授予悬浮窗权限");
        permButton.setOnClickListener(v -> {
            Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName()));
            startActivity(intent);
        });
        root.addView(permButton);

        toggleButton = makeButton("② 启动桌宠");
        toggleButton.setOnClickListener(v -> {
            if (PetService.running) {
                stopService(new Intent(this, PetService.class));
                toast("她先去休息啦");
                refreshStatusDelayed();
            } else {
                startPet();
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(12);
        root.addView(toggleButton, lp);

        Button importButton = makeButton("导入 Live2D 模型（zip）");
        importButton.setOnClickListener(v -> launchImporter());
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp2.topMargin = dp(12);
        root.addView(importButton, lp2);

        TextView tips = new TextView(this);
        tips.setText("\n小提示：\n"
                + "· 如果她被系统杀掉消失了：到系统设置里给本应用开「自启动」和「后台运行/电池无限制」，"
                + "并在最近任务里锁定本应用。\n"
                + "· 通知栏里有常驻通知，点「停止」可以关掉她；也可以点她身边的 × 。\n"
                + "· 悬浮窗会盖在其他应用上面，挡住操作时把她拖到边上或缩小即可。");
        tips.setTextSize(13);
        tips.setTextColor(Color.rgb(160, 150, 185));
        root.addView(tips);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);
        if (getIntent() != null && getIntent().getBooleanExtra("importModel", false)) {
            launchImporter();
        }
    }

    private Button makeButton(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(16);
        b.setGravity(Gravity.CENTER);
        return b;
    }

    private void startPet() {
        if (!Settings.canDrawOverlays(this)) {
            toast("先授予悬浮窗权限，她才能出现在桌面上");
            Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName()));
            startActivity(intent);
            return;
        }
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
        Intent intent = new Intent(this, PetService.class);
        if (Build.VERSION.SDK_INT >= 26) {
            startForegroundService(intent);
        } else {
            startService(intent);
        }
        toast("她来啦，拖动她换个位置吧");
        refreshStatusDelayed();
    }

    private static final int REQ_IMPORT = 42;

    private void launchImporter() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/zip");
        intent.putExtra(Intent.EXTRA_MIME_TYPES,
                new String[]{"application/zip", "application/x-zip-compressed", "*/*"});
        try {
            startActivityForResult(intent, REQ_IMPORT);
        } catch (Exception e) {
            toast("打不开文件选择器：" + e.getMessage());
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent != null && intent.getBooleanExtra("importModel", false)) {
            launchImporter();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_IMPORT || resultCode != RESULT_OK || data == null) return;
        Uri uri = data.getData();
        if (uri == null) return;
        toast("正在导入模型…");
        new Thread(() -> {
            String result;
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                result = ModelStore.importZip(this, in, queryDisplayName(uri));
            } catch (Exception e) {
                result = "{\"error\":\"读取文件失败\"}";
            }
            final String r = result;
            runOnUiThread(() -> {
                try {
                    org.json.JSONObject obj = new org.json.JSONObject(r);
                    if (obj.optBoolean("ok")) {
                        toast("导入成功：" + obj.optString("name")
                                + "，回桌宠点「模」切换");
                    } else {
                        toast("导入失败：" + obj.optString("error"));
                    }
                } catch (Exception e) {
                    toast("导入结果未知，请到桌宠「模」里查看");
                }
            });
        }).start();
    }

    private String queryDisplayName(Uri uri) {
        try (android.database.Cursor cursor = getContentResolver().query(
                uri, null, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) return cursor.getString(idx);
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatus();
    }

    private void refreshStatusDelayed() {
        statusText.postDelayed(this::refreshStatus, 600);
    }

    private void refreshStatus() {
        boolean perm = Settings.canDrawOverlays(this);
        statusText.setText("悬浮窗权限：" + (perm ? "已授予 ✓" : "未授予 ✗")
                + "　　桌宠状态：" + (PetService.running ? "运行中" : "未启动"));
        toggleButton.setText(PetService.running ? "停止桌宠" : "② 启动桌宠");
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
