package com.tungsten.fcl.ui.multiplayer;

import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.maplecraft.MultiplayerHelper;
import com.maplecraft.RoomActivity;
import com.tungsten.fcl.R;
import com.tungsten.fcl.setting.Accounts;
import com.tungsten.fclcore.auth.Account;
import com.tungsten.fclcore.auth.offline.OfflineAccount;
import com.tungsten.fcllibrary.component.ui.FCLCommonUI;

/**
 * 联机主页：遵循深色玻璃卡片视觉规范，清晰引导离线/正版互通开房与加入流程。
 */
public class MultiplayerUI extends FCLCommonUI {

    private static final int COLOR_BG = 0xFF070914;
    private static final int COLOR_CARD = 0xE610142C;
    private static final int COLOR_BORDER = 0x14FFFFFF;
    private static final int COLOR_TEXT = 0xFFF3F4F8;
    private static final int COLOR_MUTED = 0xFF8A90B4;
    private static final int COLOR_GREEN = 0xFF4ADE80;
    private static final int COLOR_AMBER = 0xFFF4B860;
    private static final int COLOR_NAVY = 0xFF0B0F24;
    private static final int COLOR_BTN_SECONDARY = 0xFF161A33;

    private TextView accountText;
    private Button switchBtn;

    public MultiplayerUI(Context context, int id) {
        super(context, id);
    }

    private int dp(int value) {
        return Math.round(value * getContext().getResources().getDisplayMetrics().density);
    }

    private GradientDrawable cardBg() {
        GradientDrawable d = new GradientDrawable();
        d.setColor(COLOR_CARD);
        d.setCornerRadius(dp(16));
        d.setStroke(dp(1), COLOR_BORDER);
        return d;
    }

    private Button pillButton(String label, boolean primary, Runnable action) {
        Button b = new Button(getContext());
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(44));
        b.setMinimumHeight(dp(44));
        b.setPadding(dp(18), dp(8), dp(18), dp(8));
        b.setTextColor(primary ? COLOR_NAVY : COLOR_TEXT);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(primary ? 0xFFFFFFFF : COLOR_BTN_SECONDARY);
        bg.setCornerRadius(dp(24));
        if (!primary) bg.setStroke(dp(1), COLOR_BORDER);
        b.setBackground(bg);
        b.setStateListAnimator(null);
        b.setOnClickListener(v -> action.run());
        return b;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        for (int id : new int[]{R.id.about_terracotta, R.id.host_tutorial, R.id.guest_tutorial,
                R.id.terracotta_feedback, R.id.about_easytier, R.id.tutorial_text_host, R.id.tutorial_text_guest}) {
            View old = findViewById(id);
            if (old != null) old.setVisibility(View.GONE);
        }

        ScrollView scroll = findViewById(R.id.multiplayer_layout_settings);
        scroll.setBackgroundColor(COLOR_BG);
        scroll.removeAllViews();

        LinearLayout content = new LinearLayout(getContext());
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20), dp(16), dp(20), dp(24));
        scroll.addView(content);

        TextView title = new TextView(getContext());
        title.setText("和朋友一起玩");
        title.setTextSize(26);
        title.setTextColor(COLOR_TEXT);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        content.addView(title);

        TextView subtitle = new TextView(getContext());
        subtitle.setText("离线账号也能和正版或离线朋友联机——房主用离线身份开房即可。");
        subtitle.setTextSize(14);
        subtitle.setTextColor(COLOR_MUTED);
        subtitle.setPadding(0, dp(4), 0, dp(16));
        content.addView(subtitle);

        // 1. 房主身份检查卡片
        LinearLayout accountCard = new LinearLayout(getContext());
        accountCard.setOrientation(LinearLayout.VERTICAL);
        accountCard.setBackground(cardBg());
        accountCard.setPadding(dp(16), dp(14), dp(16), dp(14));
        content.addView(accountCard);

        accountText = new TextView(getContext());
        accountText.setTextSize(14);
        accountText.setLineSpacing(0f, 1.35f);
        accountCard.addView(accountText);

        switchBtn = pillButton("一键切为同名离线身份", true, () -> {
            Account current = Accounts.getSelectedAccount();
            OfflineAccount offline = MultiplayerHelper.switchToSameNameOffline(current);
            refreshAccountCard();
            Toast.makeText(getContext(),
                    getContext().getString(R.string.maple_mp_switched_offline_toast, offline.getUsername()),
                    Toast.LENGTH_LONG).show();
        });
        LinearLayout.LayoutParams btnParams = new LinearLayout.LayoutParams(-1, -2);
        btnParams.topMargin = dp(12);
        accountCard.addView(switchBtn, btnParams);

        // 2. 跨网联机卡片（陶瓦 P2P）
        LinearLayout terracottaCard = new LinearLayout(getContext());
        terracottaCard.setOrientation(LinearLayout.VERTICAL);
        terracottaCard.setBackground(cardBg());
        terracottaCard.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams cardMargin = new LinearLayout.LayoutParams(-1, -2);
        cardMargin.topMargin = dp(12);
        content.addView(terracottaCard, cardMargin);

        TextView tTitle = new TextView(getContext());
        tTitle.setText("跨网联机（推荐 · 无需同一 Wi-Fi）");
        tTitle.setTextSize(16);
        tTitle.setTextColor(COLOR_TEXT);
        tTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        terracottaCard.addView(tTitle);

        TextView tBody = new TextView(getContext());
        tBody.setText("1. 房主：用离线账号进入存档 → 点暂停选「对局域网开放」→ 在游戏内右侧菜单点「多人联机 → 跨网联机 → 我想当房主」生成邀请码。\n"
                + "2. 朋友：进游戏后打开「多人联机 → 跨网联机 → 我想当房客」粘贴邀请码，连上后在多人游戏列表双击即可加入。\n"
                + "支持与手机端及电脑端（HMCL / PCL CE）跨网联机。");
        tBody.setTextSize(13);
        tBody.setTextColor(COLOR_MUTED);
        tBody.setLineSpacing(0f, 1.4f);
        tBody.setPadding(0, dp(8), 0, 0);
        terracottaCard.addView(tBody);

        // 3. 房间码直连卡片（RoomActivity）
        LinearLayout directCard = new LinearLayout(getContext());
        directCard.setOrientation(LinearLayout.VERTICAL);
        directCard.setBackground(cardBg());
        directCard.setPadding(dp(16), dp(14), dp(16), dp(14));
        content.addView(directCard, cardMargin);

        TextView dTitle = new TextView(getContext());
        dTitle.setText("同 Wi-Fi / 房间码直连");
        dTitle.setTextSize(16);
        dTitle.setTextColor(COLOR_TEXT);
        dTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        directCard.addView(dTitle);

        TextView dBody = new TextView(getContext());
        dBody.setText("适合同一 Wi-Fi、手机热点或拥有公网 IPv6 时直连，不依赖外部节点。支持自动检测本机游戏端口。");
        dBody.setTextSize(13);
        dBody.setTextColor(COLOR_MUTED);
        dBody.setLineSpacing(0f, 1.4f);
        dBody.setPadding(0, dp(6), 0, 0);
        directCard.addView(dBody);

        Button open = pillButton("打开手机开房 / 房间码面板", false, () ->
                getActivity().startActivity(new Intent(getContext(), RoomActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)));
        directCard.addView(open, btnParams);

        refreshAccountCard();
    }

    @Override
    public void onResume() {
        super.onResume();
        refreshAccountCard();
    }

    private void refreshAccountCard() {
        if (accountText == null || switchBtn == null) return;
        Account current = Accounts.getSelectedAccount();
        if (current == null) {
            accountText.setText("当前未选择账号\n开房前建议先创建一个离线账号，这样正版和离线朋友都能进你的世界。");
            accountText.setTextColor(COLOR_AMBER);
            switchBtn.setVisibility(View.VISIBLE);
            switchBtn.setText("一键创建离线账号「Player」");
        } else if (MultiplayerHelper.isOnlineAccount(current)) {
            String name = MultiplayerHelper.accountDisplayName(current);
            String offlineName = MultiplayerHelper.offlineNameFor(current.getUsername());
            accountText.setText("当前为正版/外置账号「" + name + "」\n直接开房会触发正版验证，离线朋友会进不来。切为同名离线身份即可让所有人一起玩。");
            accountText.setTextColor(COLOR_AMBER);
            switchBtn.setVisibility(View.VISIBLE);
            switchBtn.setText("一键切为同名离线身份「" + offlineName + "」");
        } else {
            String name = MultiplayerHelper.accountDisplayName(current);
            accountText.setText("当前为离线账号「" + name + "」\n可以直接开房，正版和离线朋友都能正常加入。");
            accountText.setTextColor(COLOR_GREEN);
            switchBtn.setVisibility(View.GONE);
        }
    }
}
