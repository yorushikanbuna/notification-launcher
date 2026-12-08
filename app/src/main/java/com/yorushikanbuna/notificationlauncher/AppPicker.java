package com.yorushikanbuna.notificationlauncher;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

final class AppPicker {
    private record App(String label, String packageName) {
        boolean matches(String query) {
            return label.toLowerCase(Locale.ROOT).contains(query)
                    || packageName.toLowerCase(Locale.ROOT).contains(query);
        }
    }

    static void show(Activity activity, int title, Consumer<String> select) {
        List<App> apps = installedApps(activity);
        LinearLayout content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        int inset = Math.round(20 * activity.getResources().getDisplayMetrics().density);
        content.setPadding(inset, 0, inset, 0);

        EditText search = new EditText(activity);
        search.setSingleLine(true);
        search.setHint(R.string.search_apps);
        content.addView(search);

        ListView list = new ListView(activity);
        content.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        TextView empty = new TextView(activity);
        empty.setText(R.string.no_apps);
        empty.setPadding(0, inset, 0, inset);
        content.addView(empty);

        ArrayAdapter<App> adapter = new ArrayAdapter<>(activity, android.R.layout.simple_list_item_2,
                android.R.id.text1, new ArrayList<>(apps)) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                View row = super.getView(position, convertView, parent);
                App app = getItem(position);
                ((TextView) row.findViewById(android.R.id.text1)).setText(app.label());
                ((TextView) row.findViewById(android.R.id.text2)).setText(app.packageName());
                return row;
            }
        };
        list.setAdapter(adapter);
        list.setEmptyView(empty);

        AlertDialog dialog = new AlertDialog.Builder(activity).setTitle(title).setView(content)
                .setNegativeButton(android.R.string.cancel, null).create();
        list.setOnItemClickListener((parent, view, position, id) -> {
            select.accept(adapter.getItem(position).packageName());
            dialog.dismiss();
        });
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {}

            @Override
            public void afterTextChanged(Editable text) {
                String query = text.toString().trim().toLowerCase(Locale.ROOT);
                adapter.setNotifyOnChange(false);
                adapter.clear();
                for (App app : apps) {
                    if (app.matches(query)) {
                        adapter.add(app);
                    }
                }
                adapter.notifyDataSetChanged();
            }
        });
        dialog.show();
        dialog.getWindow().setLayout(-1, (int) (activity.getWindow().getDecorView().getHeight() * 0.8));
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
    }

    private static List<App> installedApps(Activity activity) {
        PackageManager packages = activity.getPackageManager();
        Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        Map<String, App> apps = new LinkedHashMap<>();
        for (ResolveInfo result : packages.queryIntentActivities(launcher, 0)) {
            String name = result.activityInfo.packageName;
            if (!activity.getPackageName().equals(name)) {
                apps.putIfAbsent(name, new App(result.activityInfo.applicationInfo.loadLabel(packages)
                        .toString(), name));
            }
        }
        List<App> sorted = new ArrayList<>(apps.values());
        sorted.sort(Comparator.comparing(App::label, Collator.getInstance())
                .thenComparing(App::packageName));
        return sorted;
    }

    private AppPicker() {}
}
