package com.yorushikanbuna.notificationlauncher;

import android.app.Activity;
import android.app.NotificationManager;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

public final class MainActivity extends Activity {
    private final Runnable connectionObserver = this::refreshNotificationStatus;
    private RuleStore store;
    private String source;
    private String target;
    private TextView accessMessage;
    private TextView notificationStatus;
    private Button listenerAccess;
    private Button overlayAccess;
    private Button usageAccess;
    private Button sourceButton;
    private Button targetButton;
    private EditText keyword;
    private Switch enabled;

    @Override
    public void onCreate(Bundle state) {
        super.onCreate(state);
        store = new RuleStore(this);
        RuleStore.Rule saved = store.load();
        source = state == null ? saved.source() : state.getString("draft_source", saved.source());
        target = state == null ? saved.target() : state.getString("draft_target", saved.target());

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            scroll.setOnApplyWindowInsetsListener((view, insets) -> {
                Insets safe = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                view.setPadding(safe.left, safe.top, safe.right, safe.bottom);
                return insets;
            });
        }

        LinearLayout page = column();
        page.setPadding(dp(24), dp(24), dp(24), dp(28));
        page.setFocusableInTouchMode(true);
        scroll.addView(page);
        setContentView(scroll);

        add(page, text(R.string.app_name, 34, R.color.ink, true), 0);
        add(page, permissions(), 24);
        add(page, ruleEditor(saved), 24);

        Button save = button(R.color.teal, R.color.surface, Gravity.CENTER, false);
        save.setText(R.string.save_rule);
        save.setOnClickListener(view -> saveRule());
        add(page, save, 20);
        notificationStatus = text(0, 14, R.color.muted, false);
        add(page, notificationStatus, 12);

        refreshSelections();
        page.requestFocus();
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("draft_source", source);
        state.putString("draft_target", target);
    }

    @Override
    protected void onStart() {
        super.onStart();
        TriggerService.addConnectionObserver(connectionObserver);
    }

    @Override
    protected void onStop() {
        TriggerService.removeConnectionObserver(connectionObserver);
        super.onStop();
    }

    @Override
    protected void onResume() {
        super.onResume();
        boolean hasListener = hasNotificationListenerAccess();
        boolean ready = hasListener && TriggerService.canLaunchFromBackground(this);
        accessMessage.setText(ready ? R.string.access_ready : R.string.access_required);
        showAccess(listenerAccess, R.string.listener_access, hasListener);
        int overlayLabel = TriggerService.needsOverlayPermission()
                ? R.string.overlay_access : R.string.overlay_access_optional;
        showAccess(overlayAccess, overlayLabel, Settings.canDrawOverlays(this));
        refreshUsageAccess();
        refreshSelections();
        refreshNotificationStatus();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && notificationStatus != null) {
            refreshNotificationStatus();
        }
    }

    private boolean hasNotificationListenerAccess() {
        ComponentName service = new ComponentName(this, TriggerService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            return getSystemService(NotificationManager.class).isNotificationListenerAccessGranted(service);
        }

        // Android 8.0 stores the approved components as a colon-delimited secure setting.
        String listeners = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
        if (listeners != null) {
            for (String entry : listeners.split(":")) {
                if (service.equals(ComponentName.unflattenFromString(entry))) {
                    return true;
                }
            }
        }
        return false;
    }

    private LinearLayout permissions() {
        LinearLayout panel = column();
        panel.setBackground(shape(R.color.teal, 22, false));
        panel.setPadding(dp(18), dp(15), dp(18), dp(16));
        panel.addView(text(R.string.setup_title, 18, R.color.surface, true));
        accessMessage = text(0, 14, R.color.teal_light, false);
        add(panel, accessMessage, 5);

        listenerAccess = button(R.color.teal_light, R.color.ink, Gravity.START, false);
        listenerAccess.setOnClickListener(view -> openSettings(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
        add(panel, listenerAccess, 13);

        overlayAccess = button(R.color.teal_light, R.color.ink, Gravity.START, false);
        overlayAccess.setId(R.id.overlay_settings);
        overlayAccess.setOnClickListener(view -> openOverlaySettings());
        add(panel, overlayAccess, 7);
        return panel;
    }

    private LinearLayout ruleEditor(RuleStore.Rule saved) {
        LinearLayout editor = column();
        LinearLayout heading = new LinearLayout(this);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        heading.addView(text(R.string.rule_title, 21, R.color.ink, true),
                new LinearLayout.LayoutParams(0, -2, 1));
        enabled = new Switch(this);
        enabled.setText(R.string.rule_enabled);
        enabled.setTextColor(color(R.color.ink));
        enabled.setMinHeight(dp(48));
        enabled.setSwitchPadding(dp(8));
        enabled.setEnabled(saved.isConfigured());
        enabled.setChecked(saved.isConfigured() && saved.enabled());
        enabled.setOnCheckedChangeListener((button, checked) -> {
            store.setEnabled(checked);
            refreshNotificationStatus();
        });
        heading.addView(enabled);
        editor.addView(heading);

        LinearLayout fields = column();
        fields.setPadding(dp(16), dp(14), dp(16), dp(16));
        fields.setBackground(shape(R.color.surface, 16, true));
        add(editor, fields, 6);

        fields.addView(text(R.string.source_app, 14, R.color.muted, true));
        sourceButton = button(R.color.paper, R.color.ink, Gravity.START, true);
        sourceButton.setOnClickListener(view -> AppPicker.show(this, R.string.choose_source, selected -> {
            source = selected;
            refreshSelections();
        }));
        add(fields, sourceButton, 6);

        TextView keywordLabel = text(R.string.keyword_label, 14, R.color.muted, true);
        keywordLabel.setLabelFor(R.id.keyword_input);
        add(fields, keywordLabel, 14);
        keyword = new EditText(this);
        keyword.setId(R.id.keyword_input);
        keyword.setSingleLine(true);
        keyword.setInputType(InputType.TYPE_CLASS_TEXT);
        keyword.setTextColor(color(R.color.ink));
        keyword.setHintTextColor(color(R.color.muted));
        keyword.setHint(R.string.keyword_hint);
        keyword.setText(saved.keyword());
        keyword.setTextSize(16);
        keyword.setMinHeight(dp(48));
        keyword.setPadding(dp(12), dp(8), dp(12), dp(8));
        keyword.setBackground(shape(R.color.paper, 8, true));
        add(fields, keyword, 6);

        add(fields, text(R.string.target_app, 14, R.color.muted, true), 14);
        targetButton = button(R.color.paper, R.color.ink, Gravity.START, true);
        targetButton.setOnClickListener(view -> AppPicker.show(this, R.string.choose_target, selected -> {
            target = selected;
            refreshSelections();
        }));
        add(fields, targetButton, 6);

        Switch returnHome = new Switch(this);
        returnHome.setText(R.string.return_home);
        returnHome.setTextColor(color(R.color.ink));
        returnHome.setMinHeight(dp(48));
        returnHome.setSwitchPadding(dp(8));
        returnHome.setChecked(store.shouldReturnHome());
        returnHome.setOnCheckedChangeListener((button, checked) -> {
            store.setReturnHome(checked);
            refreshUsageAccess();
        });
        add(fields, returnHome, 12);

        usageAccess = button(R.color.paper, R.color.ink, Gravity.START, true);
        usageAccess.setOnClickListener(view -> openSettings(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)));
        add(fields, usageAccess, 6);
        return editor;
    }

    private void refreshUsageAccess() {
        usageAccess.setVisibility(store.shouldReturnHome() ? View.VISIBLE : View.GONE);
        showAccess(usageAccess, R.string.usage_access, ForegroundApps.hasUsageAccess(this));
    }

    private void saveRule() {
        PackageManager packages = getPackageManager();
        if (source.isEmpty() || packages.getLaunchIntentForPackage(source) == null) {
            toast(R.string.select_source_first);
            return;
        }
        String phrase = keyword.getText().toString().trim();
        if (phrase.isEmpty()) {
            keyword.setError(getString(R.string.enter_keyword));
            keyword.requestFocus();
            return;
        }
        if (target.isEmpty() || packages.getLaunchIntentForPackage(target) == null) {
            toast(R.string.select_target_first);
            return;
        }

        RuleStore.Rule saved = store.load();
        store.save(new RuleStore.Rule(source, phrase, target, saved.enabled()));
        enabled.setEnabled(true);
        enabled.setChecked(saved.enabled());
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(keyword.getWindowToken(), 0);
        keyword.clearFocus();
        refreshNotificationStatus();
        toast(R.string.rule_saved);
    }

    private void refreshNotificationStatus() {
        RuleStore.Rule rule = store.load();
        notificationStatus.setVisibility(rule.isConfigured() && rule.enabled() ? View.VISIBLE : View.GONE);
        if (hasNotificationListenerAccess() && !TriggerService.isListenerConnected()) {
            notificationStatus.setText(R.string.notification_listener_disconnected);
        } else {
            notificationStatus.setText(TriggerService.latestStatus(rule));
        }
    }

    private void refreshSelections() {
        showSelection(sourceButton, R.string.source_app, source);
        showSelection(targetButton, R.string.target_app, target);
    }

    private void showSelection(Button button, int field, String packageName) {
        String label = getString(R.string.choose_app);
        if (!packageName.isEmpty()) {
            PackageManager packages = getPackageManager();
            try {
                label = packages.getApplicationLabel(packages.getApplicationInfo(packageName, 0)).toString();
            } catch (PackageManager.NameNotFoundException exception) {
                label = getString(R.string.app_unavailable, packageName);
            }
        }
        button.setText(getString(R.string.app_selection, label));
        button.setContentDescription(getString(R.string.access_status, getString(field), label));
    }

    private void showAccess(Button button, int permission, boolean granted) {
        button.setText(getString(R.string.access_status, getString(permission),
                getString(granted ? R.string.granted : R.string.missing)));
    }

    private void openSettings(Intent intent) {
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException | SecurityException exception) {
            toast(R.string.settings_unavailable);
        }
    }

    private void openOverlaySettings() {
        Uri app = Uri.fromParts("package", getPackageName(), null);
        try {
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, app));
        } catch (ActivityNotFoundException | SecurityException exception) {
            openSettings(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app));
        }
    }

    private void toast(int message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    private LinearLayout column() {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        return column;
    }

    private void add(LinearLayout parent, View child, int top) {
        LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(-1, -2);
        layout.topMargin = dp(top);
        parent.addView(child, layout);
    }

    private TextView text(int value, int size, int tone, boolean bold) {
        TextView view = new TextView(this);
        if (value != 0) {
            view.setText(value);
        }
        view.setTextSize(size);
        view.setTextColor(color(tone));
        if (bold) {
            view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        }
        return view;
    }

    private Button button(int fill, int tone, int gravity, boolean outline) {
        Button button = new Button(this);
        button.setAllCaps(false);
        button.setTextSize(15);
        button.setTextColor(color(tone));
        button.setMinHeight(dp(48));
        button.setPadding(dp(12), dp(8), dp(12), dp(8));
        button.setGravity(gravity | Gravity.CENTER_VERTICAL);
        button.setStateListAnimator(null);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x320E6059),
                shape(fill, 8, outline), null));
        return button;
    }

    private GradientDrawable shape(int fill, int radius, boolean outline) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color(fill));
        drawable.setCornerRadius(dp(radius));
        if (outline) {
            drawable.setStroke(dp(1), color(R.color.line));
        }
        return drawable;
    }

    private int color(int resource) {
        return getColor(resource);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
