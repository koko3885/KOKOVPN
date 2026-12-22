package app.koko.vpn;

import android.Manifest;
import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.VpnService;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import static app.koko.vpn.KokoService.*;

public final class MainActivity extends Activity {
    private static final int REQUEST_VPN = 51, REQUEST_NOTIF = 52, FILL = -1, WRAP = -2;
    private static final int MINT = 0xff73f3d2, WHITE = 0xffeff8fc, LIGHT = 0xffa4bccc;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Typeface regular, bold;
    private TextView headline, description, connection, connectionName, elapsed, tx, rx, routeType, foot;
    private OrbitButton toggle;
    private long waitFor;
    private String notice = "";
    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            render();
            handler.postDelayed(this, 600);
        }
    };

    private int dp(float n) { return Math.round(getResources().getDisplayMetrics().density * n); }

    private LinearLayout box(boolean vertical, int gravity) {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(vertical ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        layout.setGravity(gravity);
        layout.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        return layout;
    }

    private LinearLayout.LayoutParams size(int width, int height) {
        return new LinearLayout.LayoutParams(width > 0 ? dp(width) : width, height > 0 ? dp(height) : height);
    }

    private void gap(LinearLayout parent, int min, float weight) {
        LinearLayout.LayoutParams lp = size(FILL, min);
        lp.weight = weight;
        parent.addView(new View(this), lp);
    }

    private TextView text(String value, float sp, int color, boolean strong, int gravity) {
        TextView txt = new TextView(this);
        txt.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG_RTL);
        txt.setGravity(gravity | Gravity.CENTER_VERTICAL);
        if (gravity == Gravity.END) {
            txt.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            txt.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_END);
        }
        txt.setTypeface(strong ? bold : regular);
        txt.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        txt.setTextColor(color);
        txt.setIncludeFontPadding(false);
        txt.setText(value);
        return txt;
    }

    private GradientDrawable rounded(int fill, int border, int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(radius));
        if (border != 0) g.setStroke(Math.max(1, dp(0.8f)), border);
        return g;
    }

    private void touch(View v, int fill, int border, int radius) {
        v.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x3073f3d2),
                rounded(fill, border, radius), rounded(Color.WHITE, 0, radius)));
        v.setClickable(true);
        v.setFocusable(true);
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        regular = Typeface.createFromAsset(getAssets(), "Vazirmatn-Regular.ttf");
        bold = Typeface.createFromAsset(getAssets(), "Vazirmatn-Bold.ttf");
        Window window = getWindow();
        window.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        window.setNavigationBarContrastEnforced(false);
        FrameLayout root = new FrameLayout(this);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xff081421, 0xff0a2130, 0xff071521, 0xff07121e}));
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets;
        });
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        FrameLayout.LayoutParams rootParams = new FrameLayout.LayoutParams(
                Math.min(dp(500), getResources().getDisplayMetrics().widthPixels), FILL, Gravity.CENTER_HORIZONTAL);
        root.addView(scroll, rootParams);
        final LinearLayout main = box(true, Gravity.CENTER_HORIZONTAL);
        int screenWidth = getResources().getConfiguration().screenWidthDp;
        int margin = screenWidth >= 395 ? 25 : 19;
        main.setPadding(0, dp(13), 0, dp(16));
        scroll.addView(main, new ScrollView.LayoutParams(FILL, WRAP));

        LinearLayout head = box(false, Gravity.CENTER_VERTICAL);
        head.setPadding(dp(margin), 0, dp(margin), 0);
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.koko_icon);
        head.addView(logo, size(41, 41));
        TextView brand = text("KOKO", 20, WHITE, true, Gravity.START);
        brand.setLetterSpacing(.06f);
        brand.setPadding(dp(7), 0, 0, 0);
        head.addView(brand, size(WRAP, WRAP));
        TextView vpn = text(" VPN", 20, MINT, true, Gravity.START);
        vpn.setLetterSpacing(.04f);
        head.addView(vpn, new LinearLayout.LayoutParams(0, WRAP, 1));
        TextView guide = text("i", 21, 0xffc3d8e3, true, Gravity.CENTER);
        guide.setTypeface(Typeface.create("serif", Typeface.BOLD_ITALIC));
        guide.setContentDescription("راهنمای اتصال و حریم خصوصی");
        touch(guide, 0xff102535, 0xff253e4f, 24);
        guide.setOnClickListener(v -> help());
        head.addView(guide, size(46, 46));
        main.addView(head, size(FILL, 49));

        gap(main, 20, .7f);
        headline = text("", 27, WHITE, true, Gravity.CENTER);
        headline.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        main.addView(headline, size(FILL, WRAP));
        gap(main, 5, 0);
        description = text("", 14, LIGHT, false, Gravity.CENTER);
        description.setPadding(dp(18), 0, dp(18), 0);
        main.addView(description, size(FILL, WRAP));
        gap(main, 7, .3f);
        toggle = new OrbitButton(this, bold);
        toggle.setOnClickListener(v -> toggleVpn());
        main.addView(toggle, size(FILL, Math.max(232, Math.min(342, (int) (screenWidth * .81f)))));
        gap(main, 9, .45f);

        LinearLayout panel = box(true, Gravity.CENTER_HORIZONTAL);
        panel.setPadding(dp(margin), 0, dp(margin), 0);
        LinearLayout route = box(false, Gravity.CENTER_VERTICAL);
        touch(route, 0xff102838, 0xff204052, 20);
        route.setOnClickListener(v -> openRouteSettings());
        route.setPadding(dp(16), dp(14), dp(15), dp(14));
        route.setMinimumHeight(dp(80));
        routeType = text("Snowflake", 12, MINT, true, Gravity.CENTER);
        routeType.setTextDirection(View.TEXT_DIRECTION_LTR);
        routeType.setLetterSpacing(.05f);
        routeType.setPadding(dp(12), dp(6), dp(12), dp(6));
        routeType.setBackground(rounded(0xff123e43, 0xff1c5252, 10));
        route.addView(routeType, size(WRAP, WRAP));
        LinearLayout right = box(true, Gravity.END);
        right.setPadding(dp(8), 0, dp(12), 0);
        connectionName = text("مسیر خودکار", 16, WHITE, true, Gravity.END);
        right.addView(connectionName, size(FILL, WRAP));
        gap(right, 3, 0);
        connection = text("تنظیم پل و استثنا برنامه‌ها", 12, LIGHT, false, Gravity.END);
        right.addView(connection, size(FILL, WRAP));
        route.addView(right, new LinearLayout.LayoutParams(0, WRAP, 1));
        ImageView globe = new ImageView(this);
        globe.setImageResource(R.drawable.world);
        globe.setPadding(dp(8), dp(8), dp(8), dp(8));
        globe.setBackground(rounded(0xff153a47, 0, 15));
        route.addView(globe, size(44, 44));
        panel.addView(route, size(FILL, WRAP));
        gap(panel, 24, 0);
        LinearLayout stats = box(false, Gravity.CENTER_VERTICAL);
        tx = metric(stats, "ارسال", "↑", 0xff83bfff);
        divider(stats);
        elapsed = metric(stats, "زمان اتصال", "", LIGHT);
        divider(stats);
        rx = metric(stats, "دریافت", "↓", MINT);
        panel.addView(stats, size(FILL, WRAP));
        main.addView(panel, size(FILL, WRAP));
        gap(main, 22, .8f);
        foot = text("", 12, 0xff89a7b9, false, Gravity.CENTER);
        foot.setPadding(dp(19), 0, dp(19), 0);
        main.addView(foot, size(FILL, WRAP));
        setContentView(root);
        render();
    }

    private TextView metric(LinearLayout row, String name, String icon, int accent) {
        LinearLayout slot = box(true, Gravity.CENTER);
        LinearLayout label = box(false, Gravity.CENTER);
        label.addView(text(name, 13, LIGHT, false, Gravity.CENTER), size(WRAP, WRAP));
        if (!icon.isEmpty()) {
            TextView mark = text(icon, 16, accent, true, Gravity.CENTER);
            mark.setTypeface(Typeface.DEFAULT_BOLD);
            mark.setPadding(dp(5), 0, 0, 0);
            label.addView(mark, size(WRAP, WRAP));
        }
        slot.addView(label, size(WRAP, 24));
        gap(slot, 5, 0);
        TextView number = text("", 16, WHITE, true, Gravity.CENTER);
        number.setTextDirection(View.TEXT_DIRECTION_LTR);
        number.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        number.setMaxLines(1);
        number.setAutoSizeTextTypeUniformWithConfiguration(10, 16, 1, TypedValue.COMPLEX_UNIT_SP);
        slot.addView(number, size(FILL, 27));
        row.addView(slot, new LinearLayout.LayoutParams(0, WRAP, 1));
        return number;
    }

    private void divider(LinearLayout row) {
        View line = new View(this);
        line.setBackgroundColor(0xff1c3443);
        row.addView(line, size(1, 34));
    }

    private void ensureNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQUEST_NOTIF);
        }
    }

    private void toggleVpn() {
        if (SystemClock.elapsedRealtime() < waitFor) return;
        notice = "";
        try {
            if (KokoService.state.active()) {
                if (KokoService.state.phase != STOPPING)
                    startService(new Intent(this, KokoService.class).setAction(STOP));
            } else {
                ensureNotificationPermission();
                Intent request = VpnService.prepare(this);
                if (request != null) startActivityForResult(request, REQUEST_VPN);
                else startVpn();
            }
        } catch (RuntimeException e) { notice = "اندروید اجازهٔ اجرای وی‌پی‌ان را نداد."; }
        waitFor = SystemClock.elapsedRealtime() + 550;
        render();
    }

    private void startVpn() {
        try {
            startForegroundService(new Intent(this, KokoService.class).setAction(START));
        } catch (RuntimeException e) {
            notice = "اجرای سرویس ممکن نشد. دوباره تلاش کن.";
        }
    }

    @Override protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (code == REQUEST_VPN) {
            if (result == RESULT_OK) startVpn();
            else notice = "برای اتصال، درخواست وی‌پی‌ان اندروید را تأیید کن.";
        }
    }

    @Override protected void onResume() { super.onResume(); handler.post(refresh); }
    @Override protected void onPause() { handler.removeCallbacks(refresh); super.onPause(); }

    private static String quantity(long n) {
        if (n < 1024) return n + " B";
        double v = n;
        int unit = 0;
        while (v >= 1024 && unit < 4) { v /= 1024; unit++; }
        return String.format(Locale.US, v >= 100 ? "%.0f %s" : "%.1f %s", v,
                new String[]{"B", "KB", "MB", "GB", "TB"}[unit]);
    }

    private static String clock(long since) {
        long s = since == 0 ? 0 : Math.max(0, (SystemClock.elapsedRealtime() - since) / 1000);
        return String.format(Locale.US, "%02d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60);
    }

    private static void put(TextView v, String s) {
        if (!s.contentEquals(v.getText())) v.setText(s);
    }

    private static String badgeForRoute(int route) {
        switch (route) {
            case RoutePolicy.SNOW: return "Snowflake";
            case RoutePolicy.OBFS: return "obfs4";
            case RoutePolicy.CUSTOM: return "Custom";
            default: return "TOR";
        }
    }

    private void render() {
        State s = KokoService.state;
        boolean on = s.phase == CONNECTED;
        boolean waiting = s.phase == STARTING || s.phase == RETRYING || s.phase == OFFLINE;
        String title, subtitle;
        switch (s.phase) {
            case STARTING:
            case RETRYING:
                title = s.phase == STARTING ? "در حال اتصال" : "جست‌وجوی مسیر";
                subtitle = s.progress > 0 && s.progress < 100
                        ? "برقراری ارتباط با شبکهٔ تور  •  " + digits(s.progress) + "٪"
                        : "در انتظار پاسخ شبکهٔ تور";
                break;
            case CONNECTED:
                title = "متصل شدی";
                subtitle = "اتصال به شبکهٔ تور برقرار است";
                break;
            case OFFLINE:
                title = "در انتظار اینترنت";
                subtitle = "با برگشت اینترنت، دوباره تلاش می‌کنیم.";
                break;
            case STOPPING:
                title = "در حال قطع اتصال"; subtitle = "بستن مسیر شبکه"; break;
            case ERROR: title = "اتصال قطع شد"; subtitle = s.detail; break;
            default: title = "آمادهٔ اتصال"; subtitle = "برای شروع دکمهٔ اتصال را بزن";
        }
        if (!s.active() && !notice.isEmpty()) subtitle = notice;
        put(headline, title);
        headline.setTextColor(on ? MINT : WHITE);
        description.setTextColor(s.phase == ERROR || !notice.isEmpty() || s.phase == OFFLINE ?
                0xfff9ca8b : LIGHT);
        put(description, subtitle);
        toggle.update(s.phase, s.progress);

        int mode = KokoPrefs.getPreferredMode(this);
        int displayRoute = s.active() ? s.route
                : (mode == KokoPrefs.MODE_AUTO ? KokoPrefs.getLastWorkingRoute(this) : mode);
        put(routeType, badgeForRoute(displayRoute));
        put(connectionName, mode == KokoPrefs.MODE_AUTO ? "مسیر خودکار" : "مسیر انتخابی");
        int excludedCount = KokoPrefs.getExcludedApps(this).size();
        String sub;
        if (s.active()) {
            sub = s.route == RoutePolicy.DIRECT ? "اتصال مستقیم به تور" : "اتصال از طریق پل تور";
        } else if (excludedCount > 0) {
            sub = "تنظیم مسیر  •  " + digits(excludedCount) + " برنامه مستثنی";
        } else {
            sub = "تنظیم پل، مسیر دستی و استثنا برنامه‌ها";
        }
        put(connection, sub);
        put(elapsed, clock(s.since));
        put(rx, quantity(s.rx));
        put(tx, quantity(s.tx));
        put(foot, waiting ? "تا برقراری اتصال، اینترنت برنامه‌ها ممکن است متوقف شود."
                : "کوکو وی‌پی‌ان ۲.۰  •  مناسب وب‌گردی  •  بدون ‎UDP‎");
    }

    private String digits(int i) {
        StringBuilder b = new StringBuilder();
        for (char ch : Integer.toString(i).toCharArray()) b.append((char) ('۰' + ch - '0'));
        return b.toString();
    }

    private void openRouteSettings() {
        Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackground(rounded(0xff102334, 0xff264254, 25));
        LinearLayout card = box(true, Gravity.END);
        card.setPadding(dp(20), dp(20), dp(20), dp(20));
        scroll.addView(card, new ScrollView.LayoutParams(FILL, WRAP));

        card.addView(text("تنظیمات مسیر و پل‌ها", 20, WHITE, true, Gravity.END), size(FILL, WRAP));
        gap(card, 6, 0);
        card.addView(text("مسیر اتصال را انتخاب کن یا پل شخصی وارد کن:", 13, LIGHT, false, Gravity.END),
                size(FILL, WRAP));
        gap(card, 14, 0);

        final int[] selected = {KokoPrefs.getPreferredMode(this)};
        final int[] modes = {
                KokoPrefs.MODE_AUTO, RoutePolicy.SNOW, RoutePolicy.OBFS,
                RoutePolicy.CUSTOM, RoutePolicy.DIRECT
        };
        final String[] titles = {
                "خودکار (پیشنهادی • ذخیره مسیر سالم)",
                "Snowflake (مناسب اینترنت ایران)",
                "obfs4 (پل‌های پیش‌فرض)",
                "پل شخصی (Custom Bridge / WebTunnel)",
                "اتصال مستقیم به شبکهٔ Tor"
        };
        final List<TextView> optionViews = new ArrayList<>();

        Runnable refreshOptions = () -> {
            for (int i = 0; i < modes.length; i++) {
                boolean active = selected[0] == modes[i];
                TextView tv = optionViews.get(i);
                tv.setTextColor(active ? 0xff062936 : WHITE);
                touch(tv, active ? MINT : 0xff143144, active ? 0 : 0xff25495c, 14);
            }
        };

        for (int i = 0; i < modes.length; i++) {
            final int modeVal = modes[i];
            TextView opt = text(titles[i], 14, WHITE, true, Gravity.END);
            opt.setPadding(dp(14), dp(12), dp(14), dp(12));
            opt.setOnClickListener(v -> {
                selected[0] = modeVal;
                refreshOptions.run();
            });
            optionViews.add(opt);
            card.addView(opt, size(FILL, WRAP));
            gap(card, 8, 0);
        }
        refreshOptions.run();

        gap(card, 8, 0);
        card.addView(text("پل شخصی (هر خط یک پل obfs4 / snowflake / webtunnel):", 13, MINT, true, Gravity.END),
                size(FILL, WRAP));
        gap(card, 6, 0);

        EditText bridgeInput = new EditText(this);
        bridgeInput.setText(KokoPrefs.getCustomBridges(this));
        bridgeInput.setHint("obfs4 ... یا webtunnel ... یا snowflake ...");
        bridgeInput.setHintTextColor(0xff5e7f93);
        bridgeInput.setTextColor(WHITE);
        bridgeInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        bridgeInput.setTypeface(Typeface.MONOSPACE);
        bridgeInput.setTextDirection(View.TEXT_DIRECTION_LTR);
        bridgeInput.setGravity(Gravity.TOP | Gravity.START);
        bridgeInput.setMinLines(3);
        bridgeInput.setMaxLines(5);
        bridgeInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        bridgeInput.setPadding(dp(12), dp(10), dp(12), dp(10));
        bridgeInput.setBackground(rounded(0xff0a1a28, 0xff24475a, 14));
        card.addView(bridgeInput, size(FILL, WRAP));

        gap(card, 14, 0);
        int excludedNow = KokoPrefs.getExcludedApps(this).size();
        TextView splitBtn = text("استثنا کردن برنامه‌ها (Split Tunneling)  •  " + digits(excludedNow),
                14, MINT, true, Gravity.CENTER);
        splitBtn.setPadding(dp(12), dp(13), dp(12), dp(13));
        touch(splitBtn, 0xff123846, 0xff265b69, 14);
        splitBtn.setOnClickListener(v -> {
            dialog.dismiss();
            openSplitTunnelDialog();
        });
        card.addView(splitBtn, size(FILL, WRAP));

        gap(card, 16, 0);
        LinearLayout actions = box(false, Gravity.CENTER_VERTICAL);
        TextView cancel = text("انصراف", 15, LIGHT, true, Gravity.CENTER);
        touch(cancel, 0xff142c3d, 0xff244254, 14);
        cancel.setOnClickListener(v -> dialog.dismiss());
        actions.addView(cancel, new LinearLayout.LayoutParams(0, dp(48), 1));
        View spacer = new View(this);
        actions.addView(spacer, size(10, 1));
        TextView save = text("ذخیره تنظیمات", 15, 0xff062936, true, Gravity.CENTER);
        touch(save, MINT, 0, 14);
        save.setOnClickListener(v -> {
            String raw = bridgeInput.getText().toString().trim();
            KokoPrefs.setCustomBridges(this, raw);
            if (selected[0] == RoutePolicy.CUSTOM && KokoPrefs.parsedCustomBridges(this).isEmpty()) {
                notice = "برای مسیر پل شخصی، حداقل یک خط پل وارد کن.";
                KokoPrefs.setPreferredMode(this, KokoPrefs.MODE_AUTO);
            } else {
                KokoPrefs.setPreferredMode(this, selected[0]);
                if (KokoService.state.active()) {
                    notice = "تنظیمات ذخیره شد؛ برای اعمال، یک بار قطع و وصل کن.";
                }
            }
            dialog.dismiss();
            render();
        });
        actions.addView(save, new LinearLayout.LayoutParams(0, dp(48), 1.4f));
        card.addView(actions, size(FILL, WRAP));

        dialog.setContentView(scroll);
        dialog.show();
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setDimAmount(.65f);
            w.setLayout(Math.min(dp(440), getResources().getDisplayMetrics().widthPixels - dp(28)),
                    WindowManager.LayoutParams.WRAP_CONTENT);
        }
    }

    private static final class AppItem implements Comparable<AppItem> {
        final String label, pkg;
        AppItem(String label, String pkg) { this.label = label; this.pkg = pkg; }
        @Override public int compareTo(AppItem o) { return label.compareToIgnoreCase(o.label); }
    }

    private void openSplitTunnelDialog() {
        PackageManager pm = getPackageManager();
        Intent launcher = new Intent(Intent.ACTION_MAIN);
        launcher.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> resolved = pm.queryIntentActivities(launcher, 0);
        HashSet<String> seen = new HashSet<>();
        List<AppItem> apps = new ArrayList<>();
        String myPkg = getPackageName();
        for (ResolveInfo ri : resolved) {
            if (ri.activityInfo == null) continue;
            String pkg = ri.activityInfo.packageName;
            if (pkg == null || pkg.equals(myPkg) || !seen.add(pkg)) continue;
            CharSequence l = ri.loadLabel(pm);
            String label = l != null ? l.toString() : pkg;
            apps.add(new AppItem(label, pkg));
        }
        Collections.sort(apps);

        Set<String> excluded = KokoPrefs.getExcludedApps(this);
        Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout container = box(true, Gravity.END);
        container.setBackground(rounded(0xff102334, 0xff264254, 24));
        container.setPadding(dp(18), dp(18), dp(18), dp(16));

        container.addView(text("برنامه‌های مستثنی (بدون VPN)", 18, WHITE, true, Gravity.END),
                size(FILL, WRAP));
        gap(container, 4, 0);
        container.addView(text("برنامه‌های تیک‌خورده مستقیم از اینترنت عادی استفاده می‌کنند (مناسب بانک، اسنپ و...):",
                12, LIGHT, false, Gravity.END), size(FILL, WRAP));
        gap(container, 10, 0);

        EditText search = new EditText(this);
        search.setHint("جست‌وجوی نام برنامه...");
        search.setHintTextColor(0xff5e7f93);
        search.setTextColor(WHITE);
        search.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        search.setTypeface(regular);
        search.setSingleLine(true);
        search.setPadding(dp(12), dp(10), dp(12), dp(10));
        search.setBackground(rounded(0xff0a1a28, 0xff24475a, 12));
        container.addView(search, size(FILL, WRAP));
        gap(container, 10, 0);

        ScrollView listScroll = new ScrollView(this);
        LinearLayout listBox = box(true, Gravity.END);
        listScroll.addView(listBox, new ScrollView.LayoutParams(FILL, WRAP));
        int listHeight = Math.min(dp(340), (int) (getResources().getDisplayMetrics().heightPixels * 0.45f));
        container.addView(listScroll, new LinearLayout.LayoutParams(FILL, listHeight));

        Runnable populate = () -> {
            String q = search.getText().toString().trim().toLowerCase(Locale.ROOT);
            listBox.removeAllViews();
            for (AppItem item : apps) {
                if (!q.isEmpty() && !item.label.toLowerCase(Locale.ROOT).contains(q)
                        && !item.pkg.toLowerCase(Locale.ROOT).contains(q)) continue;
                LinearLayout row = box(false, Gravity.CENTER_VERTICAL);
                row.setPadding(dp(6), dp(8), dp(6), dp(8));
                CheckBox cb = new CheckBox(this);
                cb.setChecked(excluded.contains(item.pkg));
                cb.setOnCheckedChangeListener((btn, checked) -> {
                    if (checked) excluded.add(item.pkg);
                    else excluded.remove(item.pkg);
                });
                row.addView(cb, size(WRAP, WRAP));
                LinearLayout meta = box(true, Gravity.END);
                meta.setPadding(dp(8), 0, dp(4), 0);
                meta.addView(text(item.label, 14, WHITE, true, Gravity.END), size(FILL, WRAP));
                meta.addView(text(item.pkg, 11, 0xff6e8fa3, false, Gravity.END), size(FILL, WRAP));
                row.addView(meta, new LinearLayout.LayoutParams(0, WRAP, 1));
                row.setOnClickListener(v -> cb.setChecked(!cb.isChecked()));
                listBox.addView(row, size(FILL, WRAP));
            }
        };
        populate.run();
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
            public void afterTextChanged(Editable s) { populate.run(); }
        });

        gap(container, 12, 0);
        TextView done = text("ذخیره لیست استثنا", 15, 0xff062936, true, Gravity.CENTER);
        touch(done, MINT, 0, 14);
        done.setOnClickListener(v -> {
            KokoPrefs.setExcludedApps(this, excluded);
            dialog.dismiss();
            render();
        });
        container.addView(done, size(FILL, 48));

        dialog.setContentView(container);
        dialog.show();
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setDimAmount(.65f);
            w.setLayout(Math.min(dp(440), getResources().getDisplayMetrics().widthPixels - dp(28)),
                    WindowManager.LayoutParams.WRAP_CONTENT);
        }
    }

    private void section(LinearLayout card, String title, String body) {
        gap(card, 19, 0);
        card.addView(text(title, 16, MINT, true, Gravity.END), size(FILL, WRAP));
        gap(card, 5, 0);
        TextView v = text(body, 14, 0xffc6d9e5, false, Gravity.END);
        v.setLineSpacing(dp(4), 1);
        card.addView(v, size(FILL, WRAP));
    }

    private void help() {
        Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackground(rounded(0xff102334, 0xff264254, 25));
        LinearLayout card = box(true, Gravity.END);
        card.setPadding(dp(22), dp(22), dp(22), dp(20));
        scroll.addView(card, new ScrollView.LayoutParams(FILL, WRAP));
        card.addView(text("دربارهٔ کوکو وی‌پی‌ان ۲.۰", 21, WHITE, true, Gravity.END), size(FILL, WRAP));
        section(card, "اتصال هوشمند و سریع", "در نسخه ۲.۰، مسیر موفق به‌صورت دائمی ذخیره می‌شود و اتصال به‌طور پیش‌فرض از پل Snowflake شروع می‌شود تا روی شبکه‌های محدود سریع‌تر وصل شود.");
        section(card, "پل شخصی و استثنا برنامه‌ها", "با لمس کارت مسیر در صفحهٔ اصلی می‌توانی مسیر دستی انتخاب کنی، پل شخصی (obfs4 / snowflake / webtunnel) وارد کنی و برنامه‌های داخلی یا بانکی را از تونل VPN مستثنی کنی.");
        section(card, "Always-On و جابه‌جایی شبکه", "این نسخه از قابلیت Always-On VPN و Kill Switch بومی اندروید پشتیبانی می‌کند و هنگام تغییر بین Wi-Fi و دیتای موبایل، مدار شبکه را بازسازی می‌کند.");
        section(card, "محدودیت‌ها و حریم خصوصی", "ترافیک TCP از شبکهٔ Tor عبور می‌کند و UDP پشتیبانی نمی‌شود. این برنامه هیچ تاریخچه‌ای ذخیره نمی‌کند و محصول رسمی پروژهٔ Tor نیست.");
        gap(card, 24, 0);
        TextView dismiss = text("متوجه شدم", 16, 0xff062936, true, Gravity.CENTER);
        touch(dismiss, MINT, 0, 16);
        dismiss.setOnClickListener(v -> dialog.dismiss());
        card.addView(dismiss, size(FILL, 51));
        dialog.setContentView(scroll);
        dialog.show();
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setDimAmount(.62f);
            w.setLayout(Math.min(dp(425), getResources().getDisplayMetrics().widthPixels - dp(32)),
                    WindowManager.LayoutParams.WRAP_CONTENT);
        }
    }
}
