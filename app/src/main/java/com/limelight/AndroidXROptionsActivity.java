package com.limelight;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.preference.PreferenceManager;
import android.text.InputType;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

/**
 * In-app launcher for Moonlight's Android XR viewing modes.
 *
 * The 2D video stream can be shown in a normal window, full-screen fill, or
 * on a movable spatial SurfaceEntity. The spatial surface is still a 2D video
 * panel; true stereoscopic display needs a host SBS/TB stream (the current
 * GTA VI/Kyty host is mono).
 */
public class AndroidXROptionsActivity extends Activity {
    private static final String PREF_HOST = "androidxr_options_host";
    private static final String PREF_APP = "androidxr_options_app";
    private static final String PREF_MODE = "androidxr_options_mode";
    private static final String PREF_HEAVY = "androidxr_options_sensors";
    private static final String PREF_HEADPOSE = "androidxr_options_headpose";
    private static final String PREF_SHAPE = "androidxr_options_shape";
    private static final String PREF_STEREO = "androidxr_options_stereo";
    private static final String[] SHAPES = {"quad", "sphere", "hemisphere"};
    private static final String[] STEREOS = {"mono", "sbs", "tb"};

    private EditText hostInput;
    private EditText appInput;
    private CheckBox headPoseBox;
    private CheckBox heavyBox;
    private Spinner shapeSpinner;
    private Spinner stereoSpinner;
    private TextView status;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);
        String hostExtra = getIntent().getStringExtra("host");
        String appExtra = getIntent().getStringExtra("appName");
        String host = hostExtra != null ? hostExtra : prefs.getString(PREF_HOST, "");
        String app = appExtra != null ? appExtra : prefs.getString(PREF_APP, "Desktop");
        String shape = prefs.getString(PREF_SHAPE, "quad");
        String stereo = prefs.getString(PREF_STEREO, "mono");

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        root.setPadding(pad, pad, pad, pad);
        root.setGravity(Gravity.CENTER_HORIZONTAL);

        TextView title = new TextView(this);
        title.setText("Moonlight XR");
        title.setTextSize(26);
        title.setGravity(Gravity.CENTER_HORIZONTAL);
        root.addView(title, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView hint = new TextView(this);
        hint.setText("All launch modes show the host's 2D video. \"Spatial\" puts that 2D video on a movable XR surface; it is not stereoscopic 3D unless the host sends SBS/TB video.");
        hint.setTextSize(13);
        hint.setPadding(0, pad / 2, 0, pad);
        root.addView(hint);

        root.addView(label("Host (paired Sunshine/GeForce PC address)"));
        hostInput = new EditText(this);
        hostInput.setSingleLine(true);
        hostInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        hostInput.setHint("e.g. host address");
        hostInput.setText(host);
        root.addView(hostInput, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        root.addView(label("App name"));
        appInput = new EditText(this);
        appInput.setSingleLine(true);
        appInput.setText(app);
        root.addView(appInput, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        root.addView(label("Launch display mode"));
        root.addView(modeButton("Launch 2D Window", "window"));
        root.addView(modeButton("Launch 2D Full", "full"));
        root.addView(modeButton("Launch Spatial (2D video)", "xr"));

        root.addView(label("Spatial surface"));
        shapeSpinner = new Spinner(this);
        ArrayAdapter<String> shapeAdapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item,
                new String[]{"Quad (flat panel)", "Sphere (wrap)", "Hemisphere"});
        shapeAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        shapeSpinner.setAdapter(shapeAdapter);
        shapeSpinner.setSelection(indexOf(SHAPES, shape));
        root.addView(row("Shape", shapeSpinner));

        stereoSpinner = new Spinner(this);
        ArrayAdapter<String> stereoAdapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item,
                new String[]{"Mono (current host)", "Side-by-side (host stereo)", "Top-bottom (host stereo)"});
        stereoAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        stereoSpinner.setAdapter(stereoAdapter);
        stereoSpinner.setSelection(indexOf(STEREOS, stereo));
        root.addView(row("Video layout", stereoSpinner));

        headPoseBox = new CheckBox(this);
        headPoseBox.setText("Send head-pose telemetry (head-look bridge; no hands/depth)");
        headPoseBox.setChecked(prefs.getBoolean(PREF_HEADPOSE, false));
        root.addView(headPoseBox);

        heavyBox = new CheckBox(this);
        heavyBox.setText("Send hands + depth telemetry (+ camera fallback; heavier)");
        heavyBox.setChecked(prefs.getBoolean(PREF_HEAVY, false));
        root.addView(heavyBox);

        status = new TextView(this);
        status.setPadding(0, pad / 2, 0, pad / 2);
        root.addView(status);

        Button normal = new Button(this);
        normal.setText("Open Moonlight (pair / manage PCs)");
        normal.setOnClickListener(v -> startActivity(new Intent(this, PcView.class)));
        root.addView(normal, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        scroll.addView(root);
        setContentView(scroll);
    }

    private static int indexOf(String[] values, String value) {
        for (int i = 0; i < values.length; i++) {
            if (values[i].equalsIgnoreCase(value)) return i;
        }
        return 0;
    }

    private TextView label(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setPadding(0, (int)(10 * getResources().getDisplayMetrics().density), 0, 0);
        return tv;
    }

    private LinearLayout row(String label, Spinner spinner) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setPadding(0, 0, (int)(8 * getResources().getDisplayMetrics().density), 0);
        row.addView(tv);
        row.addView(spinner, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    private Button modeButton(String label, String mode) {
        Button b = new Button(this);
        b.setText(label);
        b.setOnClickListener(v -> launch(mode));
        b.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return b;
    }

    private void launch(String mode) {
        String host = hostInput.getText().toString().trim();
        String app = appInput.getText().toString().trim();
        if (host.isEmpty()) {
            status.setText("Enter the host address first.");
            return;
        }
        if (app.isEmpty()) app = "Desktop";
        String shape = SHAPES[Math.max(0, Math.min(SHAPES.length - 1, shapeSpinner.getSelectedItemPosition()))];
        String stereo = STEREOS[Math.max(0, Math.min(STEREOS.length - 1, stereoSpinner.getSelectedItemPosition()))];
        boolean heavy = heavyBox.isChecked();
        boolean headPose = headPoseBox.isChecked() || heavy;

        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);
        prefs.edit()
                .putString(PREF_HOST, host)
                .putString(PREF_APP, app)
                .putString(PREF_MODE, mode)
                .putBoolean(PREF_HEADPOSE, headPoseBox.isChecked())
                .putBoolean(PREF_HEAVY, heavy)
                .putString(PREF_SHAPE, shape)
                .putString(PREF_STEREO, stereo)
                .apply();

        Intent i = new Intent(this, AndroidXRAuto.class);
        i.putExtra("host", host);
        i.putExtra("appName", app);
        i.putExtra("displayMode", mode);
        i.putExtra("resolution", "1280x720");
        i.putExtra("fps", 60);
        i.putExtra("bitrate", 8000);
        i.putExtra("videoFormat", "neverh265");
        i.putExtra("surfaceShape", shape);
        i.putExtra("stereo", stereo);
        if (headPose) {
            i.putExtra("sensorHost", host);
            i.putExtra("sensorPort", 48020);
            i.putExtra("headPose", true);
        } else {
            i.putExtra("headPose", false);
        }
        if (heavy) {
            i.putExtra("hands", true);
            i.putExtra("depth", true);
            i.putExtra("depthCamera", true);
        }
        status.setText("Launching " + mode + " on " + host + "...");
        startActivity(i);
        // The options task must leave the foreground so the launched Game /
        // XrGameActivity (which may be full-space) is visible immediately.
        finishAndRemoveTask();
    }
}
