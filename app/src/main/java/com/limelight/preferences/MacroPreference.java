package com.limelight.preferences;

import android.app.AlertDialog;
import android.content.Context;
import android.os.Bundle;
import android.preference.DialogPreference;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import com.limelight.R;
import com.limelight.binding.input.virtual_controller.MacroSequence;
import com.limelight.binding.input.virtual_controller.MacroSequence.Key;
import com.limelight.binding.input.virtual_controller.MacroSequence.Step;

import java.util.ArrayList;
import java.util.List;

public final class MacroPreference extends DialogPreference {
    private LinearLayout rows;
    private Button add;

    public MacroPreference(Context context, AttributeSet attrs) { super(context, attrs); }

    @Override protected View onCreateDialogView() {
        Context context = getContext();
        LinearLayout panel = new LinearLayout(context);
        panel.setOrientation(LinearLayout.VERTICAL);
        int padding = Math.round(16 * context.getResources().getDisplayMetrics().density);
        panel.setPadding(padding, 0, padding, 0);
        panel.setFocusableInTouchMode(true);

        ScrollView scroll = new ScrollView(context);
        panel.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(content);
        TextView instructions = new TextView(context);
        instructions.setText(R.string.macro_help);
        content.addView(instructions);
        rows = new LinearLayout(context);
        rows.setOrientation(LinearLayout.VERTICAL);
        content.addView(rows);

        add = new Button(context);
        add.setText(R.string.macro_add);
        panel.addView(add);
        add.setOnClickListener(view -> {
            addRow(MacroSequence.DEFAULT_STEP);
            scroll.post(() -> scroll.smoothScrollTo(0, content.getHeight()));
        });
        for (Step step : MacroSequence.decode(getPersistedString(null))) addRow(step);
        return panel;
    }

    private void addRow(Step step) {
        View row = LayoutInflater.from(getContext()).inflate(R.layout.macro_step, rows, false);
        Spinner keys = row.findViewById(R.id.macro_key);
        ArrayAdapter<Key> adapter = new ArrayAdapter<>(getContext(), android.R.layout.simple_spinner_item, Key.values());
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        keys.setAdapter(adapter);
        keys.setSelection(step.key.ordinal());
        ((EditText)row.findViewById(R.id.macro_hold_time)).setText(String.valueOf(step.holdMs));
        ((EditText)row.findViewById(R.id.macro_wait_time)).setText(String.valueOf(step.waitMs));
        row.findViewById(R.id.macro_remove).setOnClickListener(view -> {
            rows.removeView(row);
            updateRows();
        });
        rows.addView(row);
        updateRows();
    }

    private void updateRows() {
        int count = rows.getChildCount();
        add.setEnabled(count < MacroSequence.MAX_STEPS);
        for (int index = 0; index < count; index++) {
            View row = rows.getChildAt(index);
            ((TextView)row.findViewById(R.id.macro_number)).setText(getContext().getString(R.string.macro_step_number, index + 1));
            row.findViewById(R.id.macro_remove).setEnabled(count > 1);
        }
    }

    private int readTime(EditText field, int min) {
        try {
            int value = Integer.parseInt(field.getText().toString());
            if (value >= min && value <= MacroSequence.MAX_MS) return value;
        } catch (NumberFormatException ignored) { }
        field.requestFocus();
        field.setError(getContext().getString(R.string.macro_time_range, min, MacroSequence.MAX_MS));
        return -1;
    }

    @Override protected void showDialog(Bundle state) {
        super.showDialog(state);
        AlertDialog dialog = (AlertDialog)getDialog();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            List<Step> steps = new ArrayList<>();
            for (int index = 0; index < rows.getChildCount(); index++) {
                View row = rows.getChildAt(index);
                int hold = readTime(row.findViewById(R.id.macro_hold_time), 1);
                if (hold < 0) return;
                int wait = readTime(row.findViewById(R.id.macro_wait_time), 0);
                if (wait < 0) return;
                Spinner keys = row.findViewById(R.id.macro_key);
                steps.add(new Step((Key)keys.getSelectedItem(), hold, wait));
            }
            persistString(MacroSequence.encode(steps));
            dialog.dismiss();
        });
    }
}
