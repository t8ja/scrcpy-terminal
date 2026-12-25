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
import android.util.DisplayMetrics;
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
import com.pixi3.scrcpy.core.ScrcpySession;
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
    private RadioButton modeOverlayRadio;
    private RadioButton modeVirtualRadio;
    private RadioButton modeCroppedRadio;
    private EditText virtualSpecInput;
    private EditText cropSpecInput;
    private EditText maxSizeInput;
    private EditText bitrateInput;
    private EditText fpsInput;
    private EditText codecOptsInput;
    private EditText encoderInput;
    private CheckBox lockLandscapeCheck;
    private CheckBox screenOffCheck;
    private CheckBox showHudCheck;
    private CheckBox fullscreenAppsCheck;
    private CheckBox spsPatchCheck;
    private TextView statusLogView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
        loadPrefsAndAutoGateway();

        if (getIntent() != null && getIntent().getBooleanExtra("autoconnect", false)) {
            String extraHost = getIntent().getStringExtra("host");
            int extraPort = getIntent().getIntExtra("port", -1);
            int extraMode = getIntent().getIntExtra("mode", -1);
            if (extraHost != null && !extraHost.isEmpty()) hostInput.setText(extraHost);
            if (extraPort > 0) portInput.setText(String.valueOf(extraPort));
            if (extraMode == StreamConfig.MODE_VIRTUAL_DISPLAY) modeVirtualRadio.setChecked(true);
            else if (extraMode == StreamConfig.MODE_CROPPED_MIRROR) modeCroppedRadio.setChecked(true);
            else if (extraMode == StreamConfig.MODE_OVERLAY_DISPLAY) modeOverlayRadio.setChecked(true);
            launchStream();
        }
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(0xFF101318);
        scroll.setFillViewport(true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        root.setPadding(pad, pad, pad, pad);

        // Header
        TextView title = new TextView(this);
        title.setText("Scrcpy Terminal v2.6");
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 21);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText("Zero-Bloat Legacy Android (5.0+) Display Terminal • scrcpy v" + StreamConfig.SCRCPY_VERSION);
        subtitle.setTextColor(0xFF8FA3BF);
        subtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        subtitle.setPadding(0, dp(2), 0, dp(12));
        root.addView(subtitle);

        // Connection Card
        LinearLayout connCard = makeCard();
        connCard.addView(makeSectionLabel("HOST ADB TCP/IP CONNECTION (HOTSPOT / LAN)"));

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

        // Display Mode Card
        LinearLayout modeCard = makeCard();
        modeCard.addView(makeSectionLabel("DISPLAY MODE"));

        RadioGroup modeGroup = new RadioGroup(this);
        modeGroup.setOrientation(RadioGroup.VERTICAL);

        modeOverlayRadio = new RadioButton(this);
        modeOverlayRadio.setText("Mode C: Overlay Display (Recommended — native app launches on Android 16)");
        modeOverlayRadio.setTextColor(Color.WHITE);
        modeGroup.addView(modeOverlayRadio);

        modeVirtualRadio = new RadioButton(this);
        modeVirtualRadio.setText("Mode B: Virtual Display (new_display — Android 10–15, or ⋮ → Apps on Android 16)");
        modeVirtualRadio.setTextColor(Color.WHITE);
        modeGroup.addView(modeVirtualRadio);

        modeCroppedRadio = new RadioButton(this);
        modeCroppedRadio.setText("Mode A: Main Screen Mirror (full screen or optional crop)");
        modeCroppedRadio.setTextColor(Color.WHITE);
        modeGroup.addView(modeCroppedRadio);

        modeCard.addView(modeGroup);

        LinearLayout specRow = new LinearLayout(this);
        specRow.setOrientation(LinearLayout.HORIZONTAL);
        specRow.setPadding(0, dp(8), 0, 0);

        LinearLayout vdCol = makeLabeledField("Mode B/C Display (WxH/DPI)", virtualSpecInput = makeInput("1280x800/200", InputType.TYPE_CLASS_TEXT));
        LinearLayout.LayoutParams col1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.2f);
        col1.rightMargin = dp(8);
        specRow.addView(vdCol, col1);

        LinearLayout cropCol = makeLabeledField("Mode A Crop (optional)", cropSpecInput = makeInput("blank = full screen", InputType.TYPE_CLASS_TEXT));
        LinearLayout.LayoutParams col2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.2f);
        col2.rightMargin = dp(8);
        specRow.addView(cropCol, col2);

        LinearLayout maxCol = makeLabeledField("Mode A Max Size", maxSizeInput = makeInput("1024", InputType.TYPE_CLASS_NUMBER));
        LinearLayout.LayoutParams col3 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.8f);
        specRow.addView(maxCol, col3);

        modeCard.addView(specRow);

        // Quick Auto-Fit, DPI & Mode A presets
        LinearLayout dpiRow = new LinearLayout(this);
        dpiRow.setOrientation(LinearLayout.HORIZONTAL);
        dpiRow.setPadding(0, dp(8), 0, 0);
        dpiRow.addView(makePresetChip("Auto-Fit", () -> {
            String spec = detectClientDisplaySpec();
            virtualSpecInput.setText(spec);
            Toast.makeText(this, "Matched client display: " + spec, Toast.LENGTH_SHORT).show();
        }));
        dpiRow.addView(makePresetChip("160 DPI", () -> virtualSpecInput.setText(replaceDpi(virtualSpecInput.getText().toString(), 160))));
        dpiRow.addView(makePresetChip("200 DPI", () -> virtualSpecInput.setText(replaceDpi(virtualSpecInput.getText().toString(), 200))));
        dpiRow.addView(makePresetChip("No Crop", () -> cropSpecInput.setText("")));
        dpiRow.addView(makePresetChip("A:960", () -> maxSizeInput.setText("960")));
        dpiRow.addView(makePresetChip("A:1024", () -> maxSizeInput.setText("1024")));
        dpiRow.addView(makePresetChip("A:1280", () -> maxSizeInput.setText("1280")));
        modeCard.addView(dpiRow);

        root.addView(modeCard);

        // Stream Tuning Card
        LinearLayout tuneCard = makeCard();
        tuneCard.addView(makeSectionLabel("H.264 LOW-LATENCY TUNING (LEGACY DECODER / WI-FI)"));

        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);

        LinearLayout brCol = makeLabeledField("Bitrate (Mbps)", bitrateInput = makeInput("3", InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL));
        LinearLayout.LayoutParams half1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        half1.rightMargin = dp(8);
        row1.addView(brCol, half1);

        LinearLayout fpsCol = makeLabeledField("Max FPS", fpsInput = makeInput("30", InputType.TYPE_CLASS_NUMBER));
        LinearLayout.LayoutParams half2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        row1.addView(fpsCol, half2);
        tuneCard.addView(row1);

        LinearLayout ratePresetRow = new LinearLayout(this);
        ratePresetRow.setOrientation(LinearLayout.HORIZONTAL);
        ratePresetRow.setPadding(0, dp(6), 0, 0);
        ratePresetRow.addView(makePresetChip("1M", () -> bitrateInput.setText("1")));
        ratePresetRow.addView(makePresetChip("2M", () -> bitrateInput.setText("2")));
        ratePresetRow.addView(makePresetChip("3M", () -> bitrateInput.setText("3")));
        ratePresetRow.addView(makePresetChip("4M", () -> bitrateInput.setText("4")));
        ratePresetRow.addView(makePresetChip("24 fps", () -> fpsInput.setText("24")));
        ratePresetRow.addView(makePresetChip("30 fps", () -> fpsInput.setText("30")));
        ratePresetRow.addView(makePresetChip("40 fps", () -> fpsInput.setText("40")));
        tuneCard.addView(ratePresetRow);

        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        row2.setPadding(0, dp(8), 0, 0);

        LinearLayout optsCol = makeLabeledField("Codec Options (blank = lowest latency)", codecOptsInput = makeInput("blank (recommended)", InputType.TYPE_CLASS_TEXT));
        LinearLayout.LayoutParams half3 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.3f);
        half3.rightMargin = dp(8);
        row2.addView(optsCol, half3);

        LinearLayout encCol = makeLabeledField("Video Encoder (optional)", encoderInput = makeInput("auto (tap Encoders)", InputType.TYPE_CLASS_TEXT));
        LinearLayout.LayoutParams half4 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        row2.addView(encCol, half4);
        tuneCard.addView(row2);

        LinearLayout codecPresetRow = new LinearLayout(this);
        codecPresetRow.setOrientation(LinearLayout.HORIZONTAL);
        codecPresetRow.setPadding(0, dp(6), 0, 0);
        codecPresetRow.addView(makePresetChip("Blank (Fastest)", () -> codecOptsInput.setText("")));
        codecPresetRow.addView(makePresetChip("i-frame=2", () -> codecOptsInput.setText("i-frame-interval=2")));
        codecPresetRow.addView(makePresetChip("No B-frames", () -> codecOptsInput.setText("max-bframes=0")));
        tuneCard.addView(codecPresetRow);

        LinearLayout checkRow = new LinearLayout(this);
        checkRow.setOrientation(LinearLayout.HORIZONTAL);
        checkRow.setPadding(0, dp(8), 0, 0);

        lockLandscapeCheck = new CheckBox(this);
        lockLandscapeCheck.setText("Lock Landscape");
        lockLandscapeCheck.setTextColor(Color.WHITE);
        lockLandscapeCheck.setPadding(0, 0, dp(14), 0);
        checkRow.addView(lockLandscapeCheck);

        showHudCheck = new CheckBox(this);
        showHudCheck.setText("Show HUD");
        showHudCheck.setTextColor(Color.WHITE);
        showHudCheck.setPadding(0, 0, dp(14), 0);
        checkRow.addView(showHudCheck);

        screenOffCheck = new CheckBox(this);
        screenOffCheck.setText("Host OLED Off (Mode A)");
        screenOffCheck.setTextColor(Color.WHITE);
        checkRow.addView(screenOffCheck);

        tuneCard.addView(checkRow);

        LinearLayout checkRow2 = new LinearLayout(this);
        checkRow2.setOrientation(LinearLayout.HORIZONTAL);
        checkRow2.setPadding(0, dp(4), 0, 0);

        fullscreenAppsCheck = new CheckBox(this);
        fullscreenAppsCheck.setText("Fullscreen Apps (No Freeform)");
        fullscreenAppsCheck.setTextColor(Color.WHITE);
        fullscreenAppsCheck.setPadding(0, 0, dp(14), 0);
        checkRow2.addView(fullscreenAppsCheck);

        spsPatchCheck = new CheckBox(this);
        spsPatchCheck.setText("Zero-Reorder SPS Patch");
        spsPatchCheck.setTextColor(Color.WHITE);
        checkRow2.addView(spsPatchCheck);

        tuneCard.addView(checkRow2);
        root.addView(tuneCard);

        // Action buttons
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setPadding(0, dp(4), 0, dp(10));

        Button connectBtn = new Button(this);
        connectBtn.setText("CONNECT");
        connectBtn.setTextColor(Color.WHITE);
        connectBtn.setTypeface(Typeface.DEFAULT_BOLD);
        connectBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        connectBtn.setBackground(makeRoundedDrawable(0xFF1E88E5, dp(8)));
        connectBtn.setOnClickListener(v -> launchStream());
        LinearLayout.LayoutParams connLp = new LinearLayout.LayoutParams(0, dp(48), 1.8f);
        connLp.rightMargin = dp(8);
        actions.addView(connectBtn, connLp);

        Button encBtn = makeSecondaryButton("Encoders");
        encBtn.setOnClickListener(v -> queryHostEncoders());
        LinearLayout.LayoutParams encBtnLp = new LinearLayout.LayoutParams(0, dp(48), 0.95f);
        encBtnLp.rightMargin = dp(8);
        actions.addView(encBtn, encBtnLp);

        Button fixBtn = makeSecondaryButton("Fix Host");
        fixBtn.setBackground(makeRoundedDrawable(0xFF4E342E, dp(8)));
        fixBtn.setOnClickListener(v -> restoreHostScreen());
        LinearLayout.LayoutParams fixBtnLp = new LinearLayout.LayoutParams(0, dp(48), 0.9f);
        fixBtnLp.rightMargin = dp(8);
        actions.addView(fixBtn, fixBtnLp);

        Button keyBtn = makeSecondaryButton("ADB Key");
        keyBtn.setOnClickListener(v -> showAdbKeyDialog());
        LinearLayout.LayoutParams keyLp = new LinearLayout.LayoutParams(0, dp(48), 0.9f);
        actions.addView(keyBtn, keyLp);

        root.addView(actions);

        // Status log
        statusLogView = new TextView(this);
        statusLogView.setTextColor(0xFFA7B8CE);
        statusLogView.setTypeface(Typeface.MONOSPACE);
        statusLogView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        statusLogView.setBackground(makeRoundedDrawable(0xFF0A0D12, dp(6)));
        statusLogView.setPadding(dp(10), dp(8), dp(10), dp(8));
        statusLogView.setText("Ready. Tap Auto-Fit to match this device's screen, or Fix Host if the host screen is ever stuck dim.");
        root.addView(statusLogView);

        scroll.addView(root);
        setContentView(scroll);
    }

    private void loadPrefsAndAutoGateway() {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        int prefsVersion = prefs.getInt("prefsVersion", 1);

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

        int mode = prefs.getInt("mode", StreamConfig.MODE_OVERLAY_DISPLAY);
        if (prefsVersion < 2 && mode == StreamConfig.MODE_VIRTUAL_DISPLAY) {
            mode = StreamConfig.MODE_OVERLAY_DISPLAY;
        }
        if (mode == StreamConfig.MODE_CROPPED_MIRROR) {
            modeCroppedRadio.setChecked(true);
        } else if (mode == StreamConfig.MODE_VIRTUAL_DISPLAY) {
            modeVirtualRadio.setChecked(true);
        } else {
            modeOverlayRadio.setChecked(true);
        }

        String defaultSpec = detectClientDisplaySpec();
        virtualSpecInput.setText(prefs.getString("virtualSpec", defaultSpec));
        cropSpecInput.setText(prefs.getString("cropSpec", ""));
        maxSizeInput.setText(String.valueOf(prefs.getInt("maxSize", 1024)));
        bitrateInput.setText(prefs.getString("bitrateMbps", "3"));

        int savedFps = prefs.getInt("maxFps", 30);
        if (prefsVersion < 2 && savedFps == 40) {
            savedFps = 30;
        }
        fpsInput.setText(String.valueOf(savedFps));

        String savedCodecOpts = prefs.getString("codecOpts", "");
        if (prefsVersion < 2 && ("profile=1,i-frame-interval=2".equals(savedCodecOpts)
                || "i-frame-interval=2".equals(savedCodecOpts))) {
            savedCodecOpts = "";
        }
        codecOptsInput.setText(savedCodecOpts);

        encoderInput.setText(prefs.getString("encoder", ""));
        lockLandscapeCheck.setChecked(prefs.getBoolean("lockLandscape", true));
        boolean screenOffMirror = prefs.getBoolean("screenOffMirror", false);
        if (prefsVersion < 3) {
            screenOffMirror = false;
        }
        screenOffCheck.setChecked(screenOffMirror);
        showHudCheck.setChecked(prefs.getBoolean("showHud", false));
        fullscreenAppsCheck.setChecked(prefs.getBoolean("fullscreenApps", true));
        spsPatchCheck.setChecked(prefs.getBoolean("patchSpsZeroReorder", true));

        if (prefsVersion < 3) {
            prefs.edit()
                    .putInt("prefsVersion", 3)
                    .putInt("mode", mode)
                    .putInt("maxFps", savedFps)
                    .putString("codecOpts", savedCodecOpts)
                    .putBoolean("screenOffMirror", screenOffMirror)
                    .apply();
        }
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
        if (modeCroppedRadio.isChecked()) {
            cfg.mode = StreamConfig.MODE_CROPPED_MIRROR;
        } else if (modeVirtualRadio.isChecked()) {
            cfg.mode = StreamConfig.MODE_VIRTUAL_DISPLAY;
        } else {
            cfg.mode = StreamConfig.MODE_OVERLAY_DISPLAY;
        }

        cfg.virtualDisplaySpec = virtualSpecInput.getText().toString().trim();
        cfg.cropSpec = cropSpecInput.getText().toString().trim();
        cfg.maxSize = Math.max(480, Math.min(1920, parseIntOrDefault(maxSizeInput.getText().toString().trim(), 1024)));

        String mbpsText = bitrateInput.getText().toString().trim();
        float mbps = 3f;
        try {
            mbps = Float.parseFloat(mbpsText);
        } catch (Exception ignored) {
        }
        if (mbps < 0.5f) mbps = 0.5f;
        if (mbps > 20f) mbps = 20f;
        cfg.bitRate = Math.round(mbps * 1_000_000f);

        cfg.maxFps = Math.max(10, Math.min(60, parseIntOrDefault(fpsInput.getText().toString().trim(), 30)));
        cfg.videoCodecOptions = codecOptsInput.getText().toString().trim();
        cfg.videoEncoder = encoderInput.getText().toString().trim();
        cfg.lockLandscape = lockLandscapeCheck.isChecked();
        cfg.turnScreenOff = screenOffCheck.isChecked();
        cfg.showHud = showHudCheck.isChecked();
        cfg.fullscreenApps = fullscreenAppsCheck.isChecked();
        cfg.patchSpsZeroReorder = spsPatchCheck.isChecked();

        getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit()
                .putInt("prefsVersion", 3)
                .putString("host", cfg.host)
                .putInt("port", cfg.port)
                .putInt("mode", cfg.mode)
                .putString("virtualSpec", cfg.virtualDisplaySpec)
                .putString("cropSpec", cfg.cropSpec)
                .putInt("maxSize", cfg.maxSize)
                .putString("bitrateMbps", mbpsText)
                .putInt("maxFps", cfg.maxFps)
                .putString("codecOpts", cfg.videoCodecOptions)
                .putString("encoder", cfg.videoEncoder)
                .putBoolean("lockLandscape", cfg.lockLandscape)
                .putBoolean("screenOffMirror", cfg.turnScreenOff)
                .putBoolean("showHud", cfg.showHud)
                .putBoolean("fullscreenApps", cfg.fullscreenApps)
                .putBoolean("patchSpsZeroReorder", cfg.patchSpsZeroReorder)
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
        // Sync Show HUD checkbox in case user toggled ⋮ → HUD during the stream
        showHudCheck.setChecked(getSharedPreferences(PREFS_NAME, MODE_PRIVATE).getBoolean("showHud", false));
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
                        .setTitle("Terminal ADB Public Key")
                        .setMessage("Append this single line to /data/misc/adb/adb_keys on a rooted host (or tap Allow on first connect) to skip RSA auth prompts:\n\n" + pubKey)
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
                                    + " cleanup=false list_encoders=true"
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
                                    .setTitle("Select Host H.264 Encoder")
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

    private void restoreHostScreen() {
        final StreamConfig cfg = readAndSaveConfig();
        String[] options = new String[]{
                "1. Quick Display & Backlight Reset (keeps apps open)",
                "2. Restart SystemUI / Lockscreen (Root, keeps apps open)",
                "3. Soft Restart Display Stack (Root, ~10s, closes apps)"
        };
        new AlertDialog.Builder(this)
                .setTitle("Fix Host Display / Brightness")
                .setItems(options, (dialog, which) -> runHostRescueAction(cfg, which))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void runHostRescueAction(StreamConfig cfg, int stage) {
        String label = (stage == 0)
                ? "Running HWC OFF->ON + AOD-free sleep/wake + backlight reset on "
                : (stage == 1)
                ? "Restarting host SystemUI (lockscreen/AOD) on "
                : "Soft-restarting host display stack (SurfaceFlinger + HWC) on ";
        statusLogView.setText(label + cfg.host + ":" + cfg.port + "...");
        new Thread(() -> {
            try {
                String msg;
                if (stage == 0) {
                    msg = ScrcpySession.restoreHostDisplay(this, cfg.host, cfg.port);
                } else if (stage == 1) {
                    msg = ScrcpySession.restartHostSystemUi(this, cfg.host, cfg.port);
                } else {
                    msg = ScrcpySession.softRestartHostGraphics(this, cfg.host, cfg.port);
                }
                final String result = msg;
                runOnUiThread(() -> {
                    statusLogView.setText(result);
                    Toast.makeText(this, result.split("\n")[0], Toast.LENGTH_LONG).show();
                });
            } catch (Exception e) {
                String err = "Fix Host failed: " + (e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName());
                runOnUiThread(() -> {
                    statusLogView.setText(err);
                    Toast.makeText(this, err, Toast.LENGTH_LONG).show();
                });
            }
        }, "restore-host-screen").start();
    }

    /**
     * Auto-detects this client device's native landscape resolution (rounded to 8px for H.264
     * macroblock alignment) and a comfortable DPI for Mode B/C virtual/overlay displays.
     */
    private String detectClientDisplaySpec() {
        try {
            DisplayMetrics dm = new DisplayMetrics();
            getWindowManager().getDefaultDisplay().getRealMetrics(dm);
            int longEdge = Math.max(dm.widthPixels, dm.heightPixels);
            int shortEdge = Math.min(dm.widthPixels, dm.heightPixels);
            // Cap at 1920x1200 so legacy H.264 decoders stay within AVC Level 4.0/4.1 limits
            if (longEdge > 1920) {
                float scale = 1920f / longEdge;
                longEdge = 1920;
                shortEdge = Math.round(shortEdge * scale);
            }
            longEdge = Math.max(640, (longEdge / 8) * 8);
            shortEdge = Math.max(360, (shortEdge / 8) * 8);
            int dpi = Math.max(160, Math.min(240, dm.densityDpi > 0 ? dm.densityDpi : 200));
            return longEdge + "x" + shortEdge + "/" + dpi;
        } catch (Exception ignored) {
            return "1280x800/200";
        }
    }

    private static String replaceDpi(String currentSpec, int dpi) {
        String trimmed = currentSpec != null ? currentSpec.trim() : "";
        int slash = trimmed.indexOf('/');
        String base = slash > 0 ? trimmed.substring(0, slash) : (trimmed.isEmpty() ? "1280x800" : trimmed);
        return base + "/" + dpi;
    }

    private LinearLayout makeCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(makeRoundedDrawable(0xFF1A202B, dp(10)));
        card.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(10);
        card.setLayoutParams(lp);
        return card;
    }

    private TextView makeSectionLabel(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(0xFF64B5F6);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setPadding(0, 0, 0, dp(5));
        return tv;
    }

    private LinearLayout makeLabeledField(String label, EditText input) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextColor(0xFF9EB0C7);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        tv.setPadding(0, 0, 0, dp(3));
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
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        et.setBackground(makeRoundedDrawable(0xFF0E131A, dp(6)));
        et.setPadding(dp(8), dp(7), dp(8), dp(7));
        return et;
    }

    private Button makeSecondaryButton(String text) {
        Button btn = new Button(this);
        btn.setText(text);
        btn.setTextColor(Color.WHITE);
        btn.setAllCaps(false);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        btn.setBackground(makeRoundedDrawable(0xFF2B3547, dp(8)));
        btn.setPadding(dp(10), dp(8), dp(10), dp(8));
        return btn;
    }

    private View makePresetChip(String text, Runnable onClick) {
        TextView chip = new TextView(this);
        chip.setText(text);
        chip.setTextColor(0xFFDCE7F7);
        chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        chip.setBackground(makeRoundedDrawable(0xFF283447, dp(14)));
        chip.setPadding(dp(9), dp(4), dp(9), dp(4));
        chip.setOnClickListener(v -> onClick.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(6);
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
