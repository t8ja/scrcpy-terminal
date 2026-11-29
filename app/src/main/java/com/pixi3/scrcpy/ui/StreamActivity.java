package com.pixi3.scrcpy.ui;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.pixi3.scrcpy.core.ControlSender;
import com.pixi3.scrcpy.core.ScrcpySession;
import com.pixi3.scrcpy.core.StreamConfig;

/**
 * Full-screen immersive SurfaceView streaming activity tuned for zero-queue latency on API 21.
 */
public final class StreamActivity extends Activity implements SurfaceHolder.Callback {

    public static final String EXTRA_CONFIG = "stream_config";
    public static final String EXTRA_LAST_LOGS = "last_logs";

    private StreamConfig config;
    private FrameLayout rootContainer;
    private SurfaceView surfaceView;
    private TextView logOverlay;
    private TextView statsHud;
    private LinearLayout toolbar;
    private TextView menuToggleBtn;

    private ScrcpySession session;
    private volatile ControlSender controlSender;
    private volatile int videoWidth;
    private volatile int videoHeight;

    private final StringBuilder logBuffer = new StringBuilder();
    private boolean hudVisible = false;
    private boolean toolbarVisible = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        config = (StreamConfig) getIntent().getSerializableExtra(EXTRA_CONFIG);
        if (config == null) {
            config = new StreamConfig();
        }

        if (config.lockLandscape) {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        }

        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        applyImmersiveMode();
        buildUi();
    }

    private void buildUi() {
        rootContainer = new FrameLayout(this);
        rootContainer.setBackgroundColor(Color.BLACK);

        surfaceView = new SurfaceView(this);
        surfaceView.getHolder().addCallback(this);
        surfaceView.setOnTouchListener(this::handleSurfaceTouch);
        FrameLayout.LayoutParams svLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER);
        rootContainer.addView(surfaceView, svLp);

        logOverlay = new TextView(this);
        logOverlay.setTextColor(0xFFD6E4F5);
        logOverlay.setTypeface(Typeface.MONOSPACE);
        logOverlay.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        logOverlay.setBackgroundColor(0xCC0D1117);
        logOverlay.setPadding(dp(16), dp(14), dp(16), dp(14));
        logOverlay.setText("Initializing surface...");
        FrameLayout.LayoutParams logLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP);
        rootContainer.addView(logOverlay, logLp);

        statsHud = new TextView(this);
        statsHud.setTextColor(0xFF76FF03);
        statsHud.setTypeface(Typeface.MONOSPACE);
        statsHud.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        statsHud.setBackgroundColor(0x88000000);
        statsHud.setPadding(dp(8), dp(4), dp(8), dp(4));
        statsHud.setVisibility(View.GONE);
        FrameLayout.LayoutParams hudLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
        hudLp.setMargins(dp(8), dp(8), 0, 0);
        rootContainer.addView(statsHud, hudLp);

        LinearLayout topRight = new LinearLayout(this);
        topRight.setOrientation(LinearLayout.HORIZONTAL);
        topRight.setGravity(Gravity.CENTER_VERTICAL);

        toolbar = new LinearLayout(this);
        toolbar.setOrientation(LinearLayout.HORIZONTAL);
        toolbar.setVisibility(View.GONE);
        toolbar.setBackground(makePill(0xCC161B22, dp(18)));
        toolbar.setPadding(dp(6), dp(4), dp(6), dp(4));

        toolbar.addView(makeNavBtn("Back", () -> sendKey(KeyEvent.KEYCODE_BACK)));
        toolbar.addView(makeNavBtn("Home", () -> sendKey(KeyEvent.KEYCODE_HOME)));
        toolbar.addView(makeNavBtn("Recents", () -> sendKey(KeyEvent.KEYCODE_APP_SWITCH)));
        toolbar.addView(makeNavBtn("Notif", () -> {
            ControlSender cs = controlSender;
            if (cs != null) cs.sendExpandNotifications();
        }));
        toolbar.addView(makeNavBtn("Rotate", () -> {
            ControlSender cs = controlSender;
            if (cs != null) cs.sendRotateDevice();
        }));
        toolbar.addView(makeNavBtn("HUD", () -> {
            hudVisible = !hudVisible;
            statsHud.setVisibility(hudVisible ? View.VISIBLE : View.GONE);
        }));
        toolbar.addView(makeNavBtn("Exit", this::disconnectAndFinish));
        topRight.addView(toolbar);

        menuToggleBtn = new TextView(this);
        menuToggleBtn.setText("⋮");
        menuToggleBtn.setTextColor(0xAAFFFFFF);
        menuToggleBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        menuToggleBtn.setGravity(Gravity.CENTER);
        menuToggleBtn.setBackground(makePill(0x55000000, dp(16)));
        menuToggleBtn.setOnClickListener(v -> {
            toolbarVisible = !toolbarVisible;
            toolbar.setVisibility(toolbarVisible ? View.VISIBLE : View.GONE);
        });
        LinearLayout.LayoutParams toggleLp = new LinearLayout.LayoutParams(dp(34), dp(34));
        toggleLp.leftMargin = dp(6);
        topRight.addView(menuToggleBtn, toggleLp);

        FrameLayout.LayoutParams trLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        trLp.setMargins(dp(8), dp(8), dp(8), dp(8));
        rootContainer.addView(topRight, trLp);

        setContentView(rootContainer);
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        startSession(holder);
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        updateSurfaceLayout();
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        if (session != null) {
            session.stop();
            session = null;
        }
    }

    private void startSession(SurfaceHolder holder) {
        if (session != null) {
            session.stop();
        }
        session = new ScrcpySession(this, config, holder.getSurface(), new ScrcpySession.Callback() {
            @Override
            public void onLog(String message) {
                appendLog(message);
            }

            @Override
            public void onConnected(ControlSender sender) {
                controlSender = sender;
                appendLog("Control channel ready");
            }

            @Override
            public void onVideoSizeChanged(int width, int height) {
                videoWidth = width;
                videoHeight = height;
                runOnUiThread(() -> {
                    updateSurfaceLayout();
                    logOverlay.setVisibility(View.GONE);
                });
            }

            @Override
            public void onStatsUpdated(int fps, int droppedFps) {
                runOnUiThread(() -> {
                    if (hudVisible) {
                        statsHud.setText(videoWidth + "x" + videoHeight + " | " + fps + " fps (drop " + droppedFps + ")");
                    }
                });
            }

            @Override
            public void onDisconnected(String reason) {
                appendLog(reason);
                runOnUiThread(() -> {
                    if (!isFinishing()) {
                        returnWithLogs();
                    }
                });
            }
        });
        session.start();
    }

    private void updateSurfaceLayout() {
        int vw = videoWidth;
        int vh = videoHeight;
        int cw = rootContainer.getWidth();
        int ch = rootContainer.getHeight();
        if (vw <= 0 || vh <= 0 || cw <= 0 || ch <= 0) return;

        float videoAspect = (float) vw / (float) vh;
        float containerAspect = (float) cw / (float) ch;
        int targetW;
        int targetH;
        if (containerAspect > videoAspect) {
            targetH = ch;
            targetW = Math.round(ch * videoAspect);
        } else {
            targetW = cw;
            targetH = Math.round(cw / videoAspect);
        }

        ViewGroup.LayoutParams lp = surfaceView.getLayoutParams();
        if (lp.width != targetW || lp.height != targetH) {
            lp.width = targetW;
            lp.height = targetH;
            surfaceView.setLayoutParams(lp);
        }
    }

    private boolean handleSurfaceTouch(View v, MotionEvent event) {
        ControlSender sender = controlSender;
        int vw = videoWidth;
        int vh = videoHeight;
        int viewW = v.getWidth();
        int viewH = v.getHeight();
        if (sender == null || vw <= 0 || vh <= 0 || viewW <= 0 || viewH <= 0) {
            return true;
        }

        int actionMasked = event.getActionMasked();
        if (actionMasked == MotionEvent.ACTION_MOVE) {
            int count = event.getPointerCount();
            for (int i = 0; i < count; i++) {
                dispatchPointer(sender, MotionEvent.ACTION_MOVE, event, i, viewW, viewH, vw, vh);
            }
            return true;
        }

        int mappedAction;
        switch (actionMasked) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN:
                mappedAction = MotionEvent.ACTION_DOWN;
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP:
                mappedAction = MotionEvent.ACTION_UP;
                break;
            case MotionEvent.ACTION_CANCEL:
                mappedAction = MotionEvent.ACTION_CANCEL;
                break;
            default:
                return true;
        }

        int index = event.getActionIndex();
        dispatchPointer(sender, mappedAction, event, index, viewW, viewH, vw, vh);
        return true;
    }

    private void dispatchPointer(
            ControlSender sender,
            int action,
            MotionEvent event,
            int index,
            int viewW,
            int viewH,
            int vw,
            int vh
    ) {
        long pointerId = event.getPointerId(index);
        int x = Math.round((event.getX(index) * vw) / (float) viewW);
        int y = Math.round((event.getY(index) * vh) / (float) viewH);
        float pressure = (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) ? 0f : 1f;
        sender.sendTouch(action, pointerId, x, y, vw, vh, pressure);
    }

    private void sendKey(int keycode) {
        ControlSender sender = controlSender;
        if (sender != null) {
            sender.sendKeyTap(keycode);
        }
    }

    @Override
    public void onBackPressed() {
        if (controlSender != null) {
            sendKey(KeyEvent.KEYCODE_BACK);
        } else {
            disconnectAndFinish();
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            applyImmersiveMode();
        }
    }

    private void applyImmersiveMode() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        );
    }

    private void disconnectAndFinish() {
        if (session != null) {
            session.stop();
            session = null;
        }
        returnWithLogs();
    }

    private void returnWithLogs() {
        Intent res = new Intent();
        synchronized (logBuffer) {
            res.putExtra(EXTRA_LAST_LOGS, logBuffer.toString());
        }
        setResult(RESULT_OK, res);
        finish();
    }

    private void appendLog(String line) {
        String snapshot;
        synchronized (logBuffer) {
            if (logBuffer.length() > 3500) {
                logBuffer.delete(0, 1500);
            }
            if (logBuffer.length() > 0) {
                logBuffer.append('\n');
            }
            logBuffer.append(line);
            snapshot = logBuffer.toString();
        }
        runOnUiThread(() -> {
            if (logOverlay.getVisibility() == View.VISIBLE) {
                logOverlay.setText(snapshot);
            }
        });
    }

    private TextView makeNavBtn(String label, Runnable action) {
        TextView btn = new TextView(this);
        btn.setText(label);
        btn.setTextColor(Color.WHITE);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        btn.setPadding(dp(10), dp(6), dp(10), dp(6));
        btn.setOnClickListener(v -> action.run());
        return btn;
    }

    private GradientDrawable makePill(int color, int radiusPx) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radiusPx);
        return d;
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics()));
    }

    @Override
    protected void onDestroy() {
        if (session != null) {
            session.stop();
            session = null;
        }
        super.onDestroy();
    }
}
