package com.pixi3.scrcpy.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.pixi3.scrcpy.adb.AdbConnection;
import com.pixi3.scrcpy.adb.AdbKeyPair;
import com.pixi3.scrcpy.core.StreamConfig;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Lightweight, zero-AndroidX launcher & tuning UI for the Alcatel Pixi 3 (10) LTE.
 */
public final class MainActivity extends Activity {

    private static final String PREFS_NAME = "pixi3_scrcpy_prefs";
    private static final int REQUEST_STREAM = 1001;

    private EditText hostInput;
    private EditText portInput;
    private RadioButton modeVirtualRadio;
    private RadioButton modeCroppedRadio;
    private EditText virtualSpecInput;
    private EditText cropSpecInput;
    private EditText bitrateInput;
    private EditText fpsInput;
    private EditText codecOptsInput;
    private EditText encoderInput;
    private CheckBox lockLandscapeCheck;
    private CheckBox screenOffMirrorCheck;
    private TextView statusLogView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
        loadPrefsAndAutoGateway();

        if (getIntent() != null && getIntent().getBooleanExtra("autoconnect", false)) {
            String extraHost = getIntent().getStringExtra("host");
            int extraPort = getIntent().getIntExtra("port", -1);
            if (extraHost != null && !extraHost.isEmpty()) hostInput.setText(extraHost);
            if (extraPort > 0) portInput.setText(String.valueOf(extraPort));
            launchStream();
        }
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(0xFF101318);
        scroll.setFillViewport(true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(18);
        root.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setText("Pixi 3 Scrcpy Client");
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText("Low-Latency H.264 Client • Pure-Java ADB • scrcpy-server v" + StreamConfig.SCRCPY_VERSION);
        subtitle.setTextColor(0xFF8FA3BF);
        subtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        subtitle.setPadding(0, dp(2), 0, dp(14));
        root.addView(subtitle);

        LinearLayout connCard = makeCard();
        connCard.addView(makeSectionLabel("S10 HOTSPOT ADB CONNECTION"));

        LinearLayout hostRow = new LinearLayout(this);
        hostRow.setOrientation(LinearLayout.HORIZONTAL);
        hostRow.setGravity(Gravity.CENTER_VERTICAL);

        hostInput = makeInput("Host IP (e.g. 192.168.43.1)", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        LinearLayout.LayoutParams hostLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 3f);
        hostLp.rightMargin = dp(8);
        hostRow.addView(hostInput, hostLp);

        portInput = makeInput("Port", InputType.TYPE_CLASS_NUMBER);
        LinearLayout.LayoutParams portLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.2f);
        portLp.rightMargin = dp(8);
        hostRow.addView(portInput, portLp);

        Button gwBtn = makeSecondaryButton("Gateway IP");
        gwBtn.setOnClickListener(v -> refreshGateway(true));
        hostRow.addView(gwBtn);

        connCard.addView(hostRow);
        root.addView(connCard);

        LinearLayout modeCard = makeCard();
        modeCard.addView(makeSectionLabel("DISPLAY MODE"));

        RadioGroup modeGroup = new RadioGroup(this);
        modeGroup.setOrientation(RadioGroup.VERTICAL);

        modeVirtualRadio = new RadioButton(this);
        modeVirtualRadio.setText("Mode B: Virtual Display (1280×800, cutout-free)");
        modeVirtualRadio.setTextColor(Color.WHITE);
        modeGroup.addView(modeVirtualRadio);

        modeCroppedRadio = new RadioButton(this);
        modeCroppedRadio.setText("Mode A: Cropped Main Screen (1440:2304)");
        modeCroppedRadio.setTextColor(Color.WHITE);
        modeGroup.addView(modeCroppedRadio);

        modeCard.addView(modeGroup);

        LinearLayout specRow = new LinearLayout(this);
        specRow.setOrientation(LinearLayout.HORIZONTAL);
        specRow.setPadding(0, dp(8), 0, 0);

        LinearLayout vdCol = makeLabeledField("Virtual Display (WxH/DPI)", virtualSpecInput = makeInput("1280x800/200", InputType.TYPE_CLASS_TEXT));
        LinearLayout.LayoutParams col1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        col1.rightMargin = dp(8);
        specRow.addView(vdCol, col1);

        LinearLayout cropCol = makeLabeledField("Mode A Crop (W:H:X:Y)", cropSpecInput = makeInput("1440:2304:0:0", InputType.TYPE_CLASS_TEXT));
        LinearLayout.LayoutParams col2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        specRow.addView(cropCol, col2);

        modeCard.addView(specRow);

        LinearLayout dpiRow = new LinearLayout(this);
        dpiRow.setOrientation(LinearLayout.HORIZONTAL);
        dpiRow.setPadding(0, dp(8), 0, 0);
        dpiRow.addView(makePresetChip("160 DPI (Desktop)", () -> virtualSpecInput.setText("1280x800/160")));
        dpiRow.addView(makePresetChip("200 DPI (Tablet)", () -> virtualSpecInput.setText("1280x800/200")));
        dpiRow.addView(makePresetChip("213 DPI (Large)", () -> virtualSpecInput.setText("1280x800/213")));
        modeCard.addView(dpiRow);

        root.addView(modeCard);

        LinearLayout tuneCard = makeCard();
        tuneCard.addView(makeSectionLabel("H.264 LOW-LATENCY TUNING (MT8127 / 2.4 GHz)"));

        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);

        LinearLayout brCol = makeLabeledField("Bitrate (Mbps)", bitrateInput = makeInput("3", InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL));
        LinearLayout.LayoutParams half1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        half1.rightMargin = dp(8);
        row1.addView(brCol, half1);

        LinearLayout fpsCol = makeLabeledField("Max FPS", fpsInput = makeInput("40", InputType.TYPE_CLASS_NUMBER));
        LinearLayout.LayoutParams half2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        row1.addView(fpsCol, half2);
        tuneCard.addView(row1);

        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        row2.setPadding(0, dp(8), 0, 0);

        LinearLayout optsCol = makeLabeledField("Codec Options", codecOptsInput = makeInput("i-frame-interval=2", InputType.TYPE_CLASS_TEXT));
        LinearLayout.LayoutParams half3 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.3f);
        half3.rightMargin = dp(8);
        row2.addView(optsCol, half3);

        LinearLayout encCol = makeLabeledField("Video Encoder (optional)", encoderInput = makeInput("auto (e.g. c2.exynos.h264.encoder)", InputType.TYPE_CLASS_TEXT));
        LinearLayout.LayoutParams half4 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        row2.addView(encCol, half4);
        tuneCard.addView(row2);

        LinearLayout codecPresetRow = new LinearLayout(this);
        codecPresetRow.setOrientation(LinearLayout.HORIZONTAL);
        codecPresetRow.setPadding(0, dp(8), 0, 0);
        codecPresetRow.addView(makePresetChip("Safe (i-frame=2)", () -> codecOptsInput.setText("i-frame-interval=2")));
        codecPresetRow.addView(makePresetChip("Baseline L4", () -> codecOptsInput.setText("profile=1,level=2048,i-frame-interval=2")));
        codecPresetRow.addView(makePresetChip("No B-frames", () -> codecOptsInput.setText("max-bframes=0,i-frame-interval=2")));
        codecPresetRow.addView(makePresetChip("Clear", () -> codecOptsInput.setText("")));
        tuneCard.addView(codecPresetRow);

        LinearLayout checkRow = new LinearLayout(this);
        checkRow.setOrientation(LinearLayout.HORIZONTAL);
        checkRow.setPadding(0, dp(8), 0, 0);

        lockLandscapeCheck = new CheckBox(this);
        lockLandscapeCheck.setText("Lock Landscape");
        lockLandscapeCheck.setTextColor(Color.WHITE);
        lockLandscapeCheck.setPadding(0, 0, dp(16), 0);
        checkRow.addView(lockLandscapeCheck);

        screenOffMirrorCheck = new CheckBox(this);
        screenOffMirrorCheck.setText("Turn S10 Screen Off (Mode A)");
        screenOffMirrorCheck.setTextColor(Color.WHITE);
        checkRow.addView(screenOffMirrorCheck);

        tuneCard.addView(checkRow);
        root.addView(tuneCard);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setPadding(0, dp(6), 0, dp(10));

        Button connectBtn = new Button(this);
        connectBtn.setText("CONNECT");
        connectBtn.setTextColor(Color.WHITE);
        connectBtn.setTypeface(Typeface.DEFAULT_BOLD);
        connectBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        connectBtn.setBackground(makeRoundedDrawable(0xFF1E88E5, dp(8)));
        connectBtn.setOnClickListener(v -> launchStream());
        LinearLayout.LayoutParams connLp = new LinearLayout.LayoutParams(0, dp(48), 2f);
        connLp.rightMargin = dp(8);
        actions.addView(connectBtn, connLp);

        Button encBtn = makeSecondaryButton("Encoders");
        encBtn.setOnClickListener(v -> queryHostEncoders());
        LinearLayout.LayoutParams encBtnLp = new LinearLayout.LayoutParams(0, dp(48), 1f);
        encBtnLp.rightMargin = dp(8);
        actions.addView(encBtn, encBtnLp);

        Button keyBtn = makeSecondaryButton("ADB Key");
        keyBtn.setOnClickListener(v -> showAdbKeyDialog());
        LinearLayout.LayoutParams keyLp = new LinearLayout.LayoutParams(0, dp(48), 1f);
        actions.addView(keyBtn, keyLp);

        root.addView(actions);

        statusLogView = new TextView(this);
        statusLogView.setTextColor(0xFFA7B8CE);
        statusLogView.setTypeface(Typeface.MONOSPACE);
        statusLogView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        statusLogView.setBackground(makeRoundedDrawable(0xFF0A0D12, dp(6)));
        statusLogView.setPadding(dp(10), dp(8), dp(10), dp(8));
        statusLogView.setText("Ready. Tip: Turn OFF Bluetooth on Pixi 3 to avoid 2.4 GHz radio contention.");
        root.addView(statusLogView);

        scroll.addView(root);
        setContentView(scroll);
    }

    private void loadPrefsAndAutoGateway() {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        String savedHost = prefs.getString("host", "");
        String detectedGw = GatewayUtil.detectWifiGateway(this);

        if (detectedGw != null && !detectedGw.isEmpty()) {
            hostInput.setText(detectedGw);
            statusLogView.setText("Auto-detected Wi-Fi gateway: " + detectedGw + ":5555");
        } else if (!savedHost.isEmpty()) {
            hostInput.setText(savedHost);
        } else {
            hostInput.setText("192.168.43.1");
        }

        portInput.setText(String.valueOf(prefs.getInt("port", 5555)));
        int mode = prefs.getInt("mode", StreamConfig.MODE_VIRTUAL_DISPLAY);
        if (mode == StreamConfig.MODE_CROPPED_MIRROR) {
            modeCroppedRadio.setChecked(true);
        } else {
            modeVirtualRadio.setChecked(true);
        }
        virtualSpecInput.setText(prefs.getString("virtualSpec", "1280x800/200"));
        cropSpecInput.setText(prefs.getString("cropSpec", "1440:2304:0:0"));
        bitrateInput.setText(prefs.getString("bitrateMbps", "3"));
        fpsInput.setText(String.valueOf(prefs.getInt("maxFps", 40)));

        String savedCodecOpts = prefs.getString("codecOpts", "i-frame-interval=2");
        if ("profile=1,i-frame-interval=2".equals(savedCodecOpts)) {
            savedCodecOpts = "i-frame-interval=2";
            prefs.edit().putString("codecOpts", savedCodecOpts).apply();
        }
        codecOptsInput.setText(savedCodecOpts);
        encoderInput.setText(prefs.getString("encoder", ""));
        lockLandscapeCheck.setChecked(prefs.getBoolean("lockLandscape", true));
        screenOffMirrorCheck.setChecked(prefs.getBoolean("screenOffMirror", true));
    }

    private void refreshGateway(boolean notifyUser) {
        String gw = GatewayUtil.detectWifiGateway(this);
        if (gw != null && !gw.isEmpty()) {
            hostInput.setText(gw);
            if (notifyUser) {
                Toast.makeText(this, "Detected gateway: " + gw, Toast.LENGTH_SHORT).show();
            }
        } else if (notifyUser) {
            Toast.makeText(this, "No active Wi-Fi DHCP gateway found", Toast.LENGTH_SHORT).show();
        }
    }

    private StreamConfig readAndSaveConfig() {
        StreamConfig cfg = new StreamConfig();
        cfg.host = hostInput.getText().toString().trim();
        if (cfg.host.isEmpty()) cfg.host = "192.168.43.1";

        cfg.port = parseIntOrDefault(portInput.getText().toString().trim(), 5555);
        cfg.mode = modeCroppedRadio.isChecked()
                ? StreamConfig.MODE_CROPPED_MIRROR
                : StreamConfig.MODE_VIRTUAL_DISPLAY;
        cfg.virtualDisplaySpec = virtualSpecInput.getText().toString().trim();
        cfg.cropSpec = cropSpecInput.getText().toString().trim();

        String mbpsText = bitrateInput.getText().toString().trim();
        float mbps = 3f;
        try {
            mbps = Float.parseFloat(mbpsText);
        } catch (Exception ignored) {
        }
        if (mbps < 0.5f) mbps = 0.5f;
        if (mbps > 20f) mbps = 20f;
        cfg.bitRate = Math.round(mbps * 1_000_000f);

        cfg.maxFps = Math.max(10, Math.min(60, parseIntOrDefault(fpsInput.getText().toString().trim(), 40)));
        cfg.videoCodecOptions = codecOptsInput.getText().toString().trim();
        cfg.videoEncoder = encoderInput.getText().toString().trim();
        cfg.lockLandscape = lockLandscapeCheck.isChecked();
        cfg.turnScreenOffInMirrorMode = screenOffMirrorCheck.isChecked();

        getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit()
                .putString("host", cfg.host)
                .putInt("port", cfg.port)
                .putInt("mode", cfg.mode)
                .putString("virtualSpec", cfg.virtualDisplaySpec)
                .putString("cropSpec", cfg.cropSpec)
                .putString("bitrateMbps", mbpsText)
                .putInt("maxFps", cfg.maxFps)
                .putString("codecOpts", cfg.videoCodecOptions)
                .putString("encoder", cfg.videoEncoder)
                .putBoolean("lockLandscape", cfg.lockLandscape)
                .putBoolean("screenOffMirror", cfg.turnScreenOffInMirrorMode)
                .apply();

        return cfg;
    }

    private void launchStream() {
        StreamConfig cfg = readAndSaveConfig();
        Intent intent = new Intent(this, StreamActivity.class);
        intent.putExtra(StreamActivity.EXTRA_CONFIG, cfg);
        startActivityForResult(intent, REQUEST_STREAM);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_STREAM && data != null) {
            String logs = data.getStringExtra(StreamActivity.EXTRA_LAST_LOGS);
            if (logs != null && !logs.trim().isEmpty()) {
                statusLogView.setText(logs);
            }
        }
    }

    private void showAdbKeyDialog() {
        new Thread(() -> {
            try {
                AdbKeyPair pair = AdbKeyPair.loadOrGenerate(getFilesDir());
                String pubKey = pair.getPublicKeyString();
                runOnUiThread(() -> new AlertDialog.Builder(this)
                        .setTitle("Pixi 3 ADB Public Key")
                        .setMessage("Append this single line to /data/misc/adb/adb_keys on your rooted S10 to skip RSA auth prompts:\n\n" + pubKey)
                        .setPositiveButton("Copy Key", (d, w) -> {
                            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                            if (cm != null) {
                                cm.setPrimaryClip(ClipData.newPlainText("adbkey.pub", pubKey));
                                Toast.makeText(this, "Copied adbkey.pub to clipboard", Toast.LENGTH_SHORT).show();
                            }
                        })
                        .setNegativeButton("Close", null)
                        .show());
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Key error: " + e.getMessage(), Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    private void queryHostEncoders() {
        StreamConfig cfg = readAndSaveConfig();
        statusLogView.setText("Querying H.264 encoders on " + cfg.host + ":" + cfg.port + "...");
        new Thread(() -> {
            try {
                AdbKeyPair pair = AdbKeyPair.loadOrGenerate(getFilesDir());
                try (AdbConnection adb = AdbConnection.connect(cfg.host, cfg.port, pair, null)) {
                    byte[] jarBytes;
                    try (InputStream in = getAssets().open("scrcpy-server.jar");
                         ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                        byte[] buf = new byte[16384];
                        int r;
                        while ((r = in.read(buf)) >= 0) out.write(buf, 0, r);
                        jarBytes = out.toByteArray();
                    }
                    String remoteSize = adb.execShell("stat -c %s " + StreamConfig.REMOTE_SERVER_PATH + " 2>/dev/null").trim();
                    if (!String.valueOf(jarBytes.length).equals(remoteSize)) {
                        adb.pushFile(new ByteArrayInputStream(jarBytes), StreamConfig.REMOTE_SERVER_PATH);
                    }
                    String output = adb.execShell(
                            "CLASSPATH=" + StreamConfig.REMOTE_SERVER_PATH
                                    + " app_process / com.genymobile.scrcpy.Server " + StreamConfig.SCRCPY_VERSION
                                    + " list_encoders=true"
                    );
                    List<String> h264Encoders = new ArrayList<>();
                    for (String line : output.split("\n")) {
                        if (line.contains("video-codec=h264") && line.contains("video-encoder=")) {
                            int idx = line.indexOf("video-encoder=");
                            String name = line.substring(idx + "video-encoder=".length()).trim();
                            int space = name.indexOf(' ');
                            if (space > 0) name = name.substring(0, space);
                            if (!name.isEmpty()) h264Encoders.add(name);
                        }
                    }
                    runOnUiThread(() -> {
                        statusLogView.setText(output.trim());
                        if (!h264Encoders.isEmpty()) {
                            String[] items = h264Encoders.toArray(new String[0]);
                            new AlertDialog.Builder(this)
                                    .setTitle("Select S10 H.264 Encoder")
                                    .setItems(items, (d, which) -> {
                                        encoderInput.setText(items[which]);
                                        Toast.makeText(this, "Selected: " + items[which], Toast.LENGTH_SHORT).show();
                                    })
                                    .setNeutralButton("Use Auto", (d, w) -> encoderInput.setText(""))
                                    .setNegativeButton("Close", null)
                                    .show();
                        }
                    });
                }
            } catch (Exception e) {
                runOnUiThread(() -> statusLogView.setText("Encoder query failed: " + e.getMessage()));
            }
        }, "query-encoders").start();
    }

    private LinearLayout makeCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(makeRoundedDrawable(0xFF1A202B, dp(10)));
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(12);
        card.setLayoutParams(lp);
        return card;
    }

    private TextView makeSectionLabel(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(0xFF64B5F6);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setPadding(0, 0, 0, dp(6));
        return tv;
    }

    private LinearLayout makeLabeledField(String label, EditText input) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextColor(0xFF9EB0C7);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        tv.setPadding(0, 0, 0, dp(4));
        col.addView(tv);
        col.addView(input);
        return col;
    }

    private EditText makeInput(String hint, int inputType) {
        EditText et = new EditText(this);
        et.setHint(hint);
        et.setHintTextColor(0xFF5B6B82);
        et.setTextColor(Color.WHITE);
        et.setInputType(inputType);
        et.setSingleLine(true);
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        et.setBackground(makeRoundedDrawable(0xFF0E131A, dp(6)));
        et.setPadding(dp(10), dp(8), dp(10), dp(8));
        return et;
    }

    private Button makeSecondaryButton(String text) {
        Button btn = new Button(this);
        btn.setText(text);
        btn.setTextColor(Color.WHITE);
        btn.setAllCaps(false);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        btn.setBackground(makeRoundedDrawable(0xFF2B3547, dp(8)));
        btn.setPadding(dp(12), dp(8), dp(12), dp(8));
        return btn;
    }

    private View makePresetChip(String text, Runnable onClick) {
        TextView chip = new TextView(this);
        chip.setText(text);
        chip.setTextColor(0xFFDCE7F7);
        chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        chip.setBackground(makeRoundedDrawable(0xFF283447, dp(14)));
        chip.setPadding(dp(10), dp(5), dp(10), dp(5));
        chip.setOnClickListener(v -> onClick.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(8);
        chip.setLayoutParams(lp);
        return chip;
    }

    private GradientDrawable makeRoundedDrawable(int color, int radiusPx) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radiusPx);
        return d;
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics()));
    }

    private static int parseIntOrDefault(String s, int fallback) {
        try {
            return Integer.parseInt(s);
        } catch (Exception e) {
            return fallback;
        }
    }
}
