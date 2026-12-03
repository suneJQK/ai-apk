package com.sunejqk.automacro;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

public class MainActivity extends Activity {
    private static final int REQ_EXPORT = 10;
    private static final int REQ_IMPORT = 11;

    private final java.util.ArrayList<Macro> macros = new java.util.ArrayList<>();
    private ArrayAdapter<Macro> adapter;
    private TextView statusText;
    private android.widget.Button floatingToggle;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        statusText = findViewById(R.id.statusText);
        ListView list = findViewById(R.id.macroList);
        TextView empty = findViewById(R.id.emptyText);
        list.setEmptyView(empty);

        adapter = new MacroAdapter();
        list.setAdapter(adapter);

        findViewById(R.id.addMacro).setOnClickListener(v -> {
            Macro m = Macro.blank();
            MacroStore.save(this, m);
            openEditor(m.id);
        });
        findViewById(R.id.addTft).setOnClickListener(v -> showTftTemplates());
        findViewById(R.id.stopAll).setOnClickListener(v -> {
            MacroRunnerService.stop(this);
            AutoRollService.stop(this);
            Toast.makeText(this, "Đã gửi lệnh dừng", Toast.LENGTH_SHORT).show();
        });
        findViewById(R.id.autoRoll).setOnClickListener(v ->
                startActivity(new Intent(this, AutoRollActivity.class)));
        floatingToggle = findViewById(R.id.floatingToggle);
        floatingToggle.setOnClickListener(v -> toggleFloatingMenu());
        statusText.setOnClickListener(v -> openAccessibilitySettings());

        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }

        if (!getPreferences(MODE_PRIVATE).getBoolean("seen_help", false)) {
            getPreferences(MODE_PRIVATE).edit().putBoolean("seen_help", true).apply();
            showHelp();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
        updateFloatingToggle();
    }

    private void toggleFloatingMenu() {
        boolean enable = !FloatingMenuPrefs.enabled(this);
        FloatingMenuPrefs.setEnabled(this, enable);
        MacroAccessibilityService svc = MacroAccessibilityService.get();
        if (enable) {
            if (svc != null) {
                svc.showFloatingMenu();
                Toast.makeText(this, "Đã bật phím trợ năng nổi", Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(this,
                        "Bật dịch vụ trợ năng AutoMacro để dùng phím nổi", Toast.LENGTH_LONG).show();
                openAccessibilitySettings();
            }
        } else if (svc != null) {
            svc.hideFloatingMenu();
        }
        updateFloatingToggle();
    }

    private void updateFloatingToggle() {
        if (floatingToggle == null) return;
        floatingToggle.setText(FloatingMenuPrefs.enabled(this)
                ? R.string.btn_floating_off : R.string.btn_floating_on);
    }

    private void refresh() {
        macros.clear();
        macros.addAll(MacroStore.list(this));
        adapter.notifyDataSetChanged();
        boolean on = isAccessibilityEnabled();
        statusText.setText(on ? R.string.status_a11y_on : R.string.status_a11y_off);
        statusText.setBackgroundColor(on ? 0xFFDFF0D8 : 0xFFEEEEEE);
    }

    private boolean isAccessibilityEnabled() {
        if (MacroAccessibilityService.isConnected()) return true;
        String flat = Settings.Secure.getString(getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (flat == null) return false;
        ComponentName me = new ComponentName(this, MacroAccessibilityService.class);
        return flat.toLowerCase().contains(me.flattenToString().toLowerCase());
    }

    private void openAccessibilitySettings() {
        Toast.makeText(this, "Tìm AutoMacro và bật dịch vụ trợ năng", Toast.LENGTH_LONG).show();
        try {
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        } catch (Exception e) {
            Toast.makeText(this, "Không mở được Cài đặt trợ năng", Toast.LENGTH_SHORT).show();
        }
    }

    private void showTftTemplates() {
        String[] items = {
                "TFT - Vòng trận (mở game, chờ, bấm Sẵn sàng)",
                "TFT - Vòng shop (quét 5 ô tướng + refresh)"
        };
        new AlertDialog.Builder(this)
                .setTitle("Chọn mẫu TFT")
                .setItems(items, (d, which) -> {
                    Macro m = which == 0 ? Macro.tftMatchTemplate() : Macro.tftShopTemplate();
                    MacroStore.save(this, m);
                    Toast.makeText(this,
                            "Toạ độ trong mẫu chỉ là ước lượng — hãy chỉnh theo màn hình của bạn",
                            Toast.LENGTH_LONG).show();
                    openEditor(m.id);
                })
                .show();
    }

    private void openEditor(String id) {
        Intent i = new Intent(this, MacroEditActivity.class);
        i.putExtra(MacroEditActivity.EXTRA_MACRO_ID, id);
        startActivity(i);
    }

    private void runMacro(Macro m) {
        if (MacroRunnerService.isRunning() || AutoRollService.isRunning()) {
            Toast.makeText(this, "Đang có macro/Auto Roll chạy — bấm Dừng trước", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!isAccessibilityEnabled()) {
            new AlertDialog.Builder(this)
                    .setTitle("Cần bật trợ năng")
                    .setMessage("AutoMacro cần dịch vụ trợ năng để chạm/vuốt thay bạn. Bật xong quay lại app rồi bấm Chạy.")
                    .setPositiveButton("Mở Cài đặt", (d, w) -> openAccessibilitySettings())
                    .setNegativeButton(R.string.btn_cancel, null)
                    .show();
            return;
        }
        MacroRunnerService.start(this, m.id);
        Toast.makeText(this, "Đang chạy: " + m.name + " — chuyển sang game", Toast.LENGTH_SHORT).show();
    }

    private void deleteMacro(Macro m) {
        new AlertDialog.Builder(this)
                .setTitle("Xoá macro?")
                .setMessage(m.name)
                .setPositiveButton(R.string.btn_delete, (d, w) -> {
                    MacroStore.delete(this, m.id);
                    refresh();
                })
                .setNegativeButton(R.string.btn_cancel, null)
                .show();
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        menu.add(0, 1, 0, R.string.menu_export);
        menu.add(0, 2, 1, R.string.menu_import);
        menu.add(0, 3, 2, R.string.menu_help);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        switch (item.getItemId()) {
            case 1:
                Intent create = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                create.addCategory(Intent.CATEGORY_OPENABLE);
                create.setType("application/json");
                create.putExtra(Intent.EXTRA_TITLE, "automacro-backup.json");
                startActivityForResult(create, REQ_EXPORT);
                return true;
            case 2:
                Intent open = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                open.addCategory(Intent.CATEGORY_OPENABLE);
                open.setType("*/*");
                startActivityForResult(open, REQ_IMPORT);
                return true;
            case 3:
                showHelp();
                return true;
            default:
                return super.onOptionsItemSelected(item);
        }
    }

    private void showHelp() {
        new AlertDialog.Builder(this)
                .setTitle("Hướng dẫn")
                .setMessage(R.string.help_text)
                .setPositiveButton("Đã hiểu", null)
                .show();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (requestCode == REQ_EXPORT) {
            try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                if (out == null) throw new Exception("no stream");
                out.write(MacroStore.exportAll(this).getBytes(StandardCharsets.UTF_8));
                Toast.makeText(this, "Đã xuất macro", Toast.LENGTH_SHORT).show();
            } catch (Exception e) {
                Toast.makeText(this, "Xuất thất bại: " + e.getMessage(), Toast.LENGTH_LONG).show();
            }
        } else if (requestCode == REQ_IMPORT) {
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                if (in == null) throw new Exception("no stream");
                String json = new String(readAll(in), StandardCharsets.UTF_8);
                int n = MacroStore.importJson(this, json);
                Toast.makeText(this, "Đã nhập " + n + " macro", Toast.LENGTH_SHORT).show();
                refresh();
            } catch (Exception e) {
                Toast.makeText(this, "Nhập thất bại: " + e.getMessage(), Toast.LENGTH_LONG).show();
            }
        }
    }

    private static byte[] readAll(InputStream in) throws java.io.IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
        return out.toByteArray();
    }

    private class MacroAdapter extends ArrayAdapter<Macro> {
        MacroAdapter() {
            super(MainActivity.this, R.layout.row_macro, macros);
        }

        @Override
        public View getView(int position, View convertView, android.view.ViewGroup parent) {
            View v = convertView;
            if (v == null) {
                v = getLayoutInflater().inflate(R.layout.row_macro, parent, false);
            }
            Macro m = macros.get(position);
            ((TextView) v.findViewById(R.id.macroName)).setText(m.name);
            String loop = m.loopCount == 0 ? "lặp vô hạn" : m.loopCount + " vòng";
            ((TextView) v.findViewById(R.id.macroSummary)).setText(
                    m.actions.size() + " bước • " + loop + " • nghỉ bước " + m.stepDelayMs
                            + "ms • nghỉ vòng " + m.loopDelayMs + "ms");
            v.findViewById(R.id.runButton).setOnClickListener(x -> runMacro(m));
            v.findViewById(R.id.editButton).setOnClickListener(x -> openEditor(m.id));
            v.findViewById(R.id.deleteButton).setOnClickListener(x -> deleteMacro(m));
            return v;
        }
    }
}