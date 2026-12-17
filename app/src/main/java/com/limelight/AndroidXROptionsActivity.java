package com.limelight;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.preference.PreferenceManager;
import android.text.InputType;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * In-app launcher for the Android XR display modes.
 *
 * The adb-only AndroidXRAuto activity remains the headless entry point, but
 * this screen lets a user open Moonlight XR from the launcher, enter/pick a
 * paired host, choose 2D window / 2D full / 3D spatial surface, optionally
 * start the XR sensor channel, and launch without adb commands.
 */
public class AndroidXROptionsActivity extends Activity {
    private static final String PREF_HOST = "androidxr_options_host";
    private static final String PREF_APP = "androidxr_options_app";
    private static final String PREF_MODE = "androidxr_options_mode";
    private static final String PREF_SENSORS = "androidxr_options_sensors";

    private EditText hostInput;
    private EditText appInput;
    private RadioGroup modeGroup;
    private CheckBox sensorsBox;
    private TextView status;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);
        String hostExtra = getIntent().getStringExtra("host");
        String appExtra = getIntent().getStringExtra("appName");
        String modeExtra = getIntent().getStringExtra("displayMode");
        String host = hostExtra != null ? hostExtra : prefs.getString(PREF_HOST, "");
        String app = appExtra != null ? appExtra : prefs.getString(PREF_APP, "Desktop");
        String mode = modeExtra != null ? modeExtra : prefs.getString(PREF_MODE, "window");

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (24 * getResources().getDisplayMetrics().density);
        root.setPadding(pad, pad, pad, pad);
        root.setGravity(Gravity.CENTER_HORIZONTAL);

        TextView title = new TextView(this);
        title.setText("Moonlight XR");
        title.setTextSize(26);
        title.setGravity(Gravity.CENTER_HORIZONTAL);
        root.addView(title, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView hint = new TextView(this);
        hint.setText("2D uses a normal Android window or fill mode. 3D uses the movable spatial surface (not stereoscopic VR).");
        hint.setTextSize(14);
        hint.setPadding(0, pad / 2, 0, pad);
        root.addView(hint);

        root.addView(label("Host (paired Sunshine/GeForce PC address)"));
        hostInput = new EditText(this);
        hostInput.setSingleLine(true);
        hostInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        hostInput.setHint("e.g. 192.0.2.10 or hostname");
        hostInput.setText(host);
        root.addView(hostInput, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        root.addView(label("App name"));
        appInput = new EditText(this);
        appInput.setSingleLine(true);
        appInput.setText(app);
        root.addView(appInput, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        root.addView(label("Display mode"));
        modeGroup = new RadioGroup(this);
        modeGroup.setOrientation(RadioGroup.VERTICAL);
        RadioButton w = new RadioButton(this);
        w.setId(101);
        w.setText("2D Window (normal system window)");
        RadioButton f = new RadioButton(this);
        f.setId(102);
        f.setText("2D Full (fill screen)");
        RadioButton x = new RadioButton(this);
        x.setId(103);
        x.setText("3D Spatial (movable XR surface)");
        modeGroup.addView(w);
        modeGroup.addView(f);
        modeGroup.addView(x);
        root.addView(modeGroup);
        if ("xr".equalsIgnoreCase(mode)) x.setChecked(true);
        else if ("full".equalsIgnoreCase(mode)) f.setChecked(true);
        else w.setChecked(true);

        sensorsBox = new CheckBox(this);
        sensorsBox.setText("Enable XR sensors (hands, depth, camera fallback; heavier)");
        sensorsBox.setChecked(prefs.getBoolean(PREF_SENSORS, false));
        root.addView(sensorsBox);

        status = new TextView(this);
        status.setPadding(0, pad / 2, 0, pad / 2);
        root.addView(status);

        Button launch = new Button(this);
        launch.setText("Launch");
        launch.setOnClickListener(v -> launch());
        root.addView(launch, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        Button normal = new Button(this);
        normal.setText("Open Moonlight (pair / manage PCs)");
        normal.setOnClickListener(v -> startActivity(new Intent(this, PcView.class)));
        root.addView(normal, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        scroll.addView(root);
        setContentView(scroll);
    }

    private TextView label(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setPadding(0, (int)(12 * getResources().getDisplayMetrics().density), 0, 0);
        return tv;
    }

    private void launch() {
        String host = hostInput.getText().toString().trim();
        String app = appInput.getText().toString().trim();
        if (host.isEmpty()) {
            status.setText("Enter the host address first.");
            return;
        }
        if (app.isEmpty()) app = "Desktop";
        String mode = "window";
        int checked = modeGroup.getCheckedRadioButtonId();
        if (checked == 102) mode = "full";
        else if (checked == 103) mode = "xr";

        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);
        prefs.edit()
                .putString(PREF_HOST, host)
                .putString(PREF_APP, app)
                .putString(PREF_MODE, mode)
                .putBoolean(PREF_SENSORS, sensorsBox.isChecked())
                .apply();

        Intent i = new Intent(this, AndroidXRAuto.class);
        i.putExtra("host", host);
        i.putExtra("appName", app);
        i.putExtra("displayMode", mode);
        i.putExtra("resolution", "1280x720");
        i.putExtra("fps", 60);
        i.putExtra("bitrate", 8000);
        i.putExtra("videoFormat", "neverh265");
        // Keep the XR sensor/camera streams opt-in; view-only 3D must not open
        // the glasses camera just for head/hand/depth telemetry.
        if (sensorsBox.isChecked()) {
            i.putExtra("sensorHost", host);
            i.putExtra("sensorPort", 48020);
            i.putExtra("hands", true);
            i.putExtra("depth", true);
            i.putExtra("depthCamera", true);
            i.putExtra("headPose", true);
        } else {
            i.putExtra("headPose", false);
        }
        status.setText("Launching " + mode + " mode on " + host + "...");
        startActivity(i);
    }
}
