package com.limelight.binding.input.virtual_controller;

import com.limelight.nvstream.input.ControllerPacket;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class MacroSequence {
    public static final String PREF_KEY = "osc_macro_sequence";
    public static final int MAX_STEPS = 32;
    public static final int MAX_MS = 60000;

    public enum Key {
        A(ControllerPacket.A_FLAG), B(ControllerPacket.B_FLAG), X(ControllerPacket.X_FLAG), Y(ControllerPacket.Y_FLAG),
        LB(ControllerPacket.LB_FLAG), RB(ControllerPacket.RB_FLAG), LT(0), RT(0),
        L3(ControllerPacket.LS_CLK_FLAG), R3(ControllerPacket.RS_CLK_FLAG),
        UP(ControllerPacket.UP_FLAG, "↑"), DOWN(ControllerPacket.DOWN_FLAG, "↓"),
        LEFT(ControllerPacket.LEFT_FLAG, "←"), RIGHT(ControllerPacket.RIGHT_FLAG, "→"),
        START(ControllerPacket.PLAY_FLAG), BACK(ControllerPacket.BACK_FLAG), GUIDE(ControllerPacket.SPECIAL_BUTTON_FLAG);

        final int mask;
        private final String label;
        Key(int mask) { this(mask, null); }
        Key(int mask, String label) { this.mask = mask; this.label = label; }
        @Override public String toString() { return label == null ? name() : label; }
    }

    public static final class Step {
        public final Key key;
        public final int holdMs;
        public final int waitMs;

        public Step(Key key, int holdMs, int waitMs) {
            if (key == null || holdMs < 1 || holdMs > MAX_MS || waitMs < 0 || waitMs > MAX_MS) {
                throw new IllegalArgumentException();
            }
            this.key = key;
            this.holdMs = holdMs;
            this.waitMs = waitMs;
        }
    }

    public static final Step DEFAULT_STEP = new Step(Key.A, 100, 50);

    public static String encode(List<Step> steps) {
        StringBuilder result = new StringBuilder();
        for (Step step : steps) {
            if (result.length() > 0) result.append(',');
            result.append(step.key.name()).append(':').append(step.holdMs).append(':').append(step.waitMs);
        }
        return result.toString();
    }

    public static List<Step> decode(String encoded) {
        if (encoded != null) {
            try {
                String[] entries = encoded.split(",", -1);
                if (entries.length > MAX_STEPS) throw new IllegalArgumentException();
                List<Step> result = new ArrayList<>(entries.length);
                for (String entry : entries) {
                    String[] fields = entry.split(":", -1);
                    if (fields.length != 3) throw new IllegalArgumentException();
                    result.add(new Step(Key.valueOf(fields[0]), Integer.parseInt(fields[1]), Integer.parseInt(fields[2])));
                }
                return Collections.unmodifiableList(result);
            } catch (IllegalArgumentException ignored) {
            }
        }
        return Collections.singletonList(DEFAULT_STEP);
    }

    private MacroSequence() { }
}
