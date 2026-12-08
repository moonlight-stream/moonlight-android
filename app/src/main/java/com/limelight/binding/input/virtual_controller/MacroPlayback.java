package com.limelight.binding.input.virtual_controller;

import java.util.List;

final class MacroPlayback implements Runnable {
    interface Output {
        void publish();
        void schedule(Runnable task, int delayMs);
        void cancel(Runnable task);
    }

    private final Output output;
    private List<MacroSequence.Step> steps;
    private int index;
    private MacroSequence.Key pressed;

    MacroPlayback(Output output) { this.output = output; }

    void start(List<MacroSequence.Step> sequence) {
        if (steps != null || sequence.isEmpty()) return;
        steps = sequence;
        index = 0;
        run();
    }

    void stop() {
        output.cancel(this);
        steps = null;
        if (pressed != null) {
            pressed = null;
            output.publish();
        }
    }

    @Override public void run() {
        if (steps == null) return;
        MacroSequence.Step step = steps.get(index);
        int delayMs;
        if (pressed == null) {
            pressed = step.key;
            delayMs = step.holdMs;
        } else {
            pressed = null;
            index = (index + 1) % steps.size();
            delayMs = step.waitMs;
        }
        output.publish();
        output.schedule(this, delayMs);
    }

    int buttons(short manual) { return (manual & 0xffff) | (pressed == null ? 0 : pressed.mask); }
    byte leftTrigger(byte manual) { return pressed == MacroSequence.Key.LT ? (byte) 0xff : manual; }
    byte rightTrigger(byte manual) { return pressed == MacroSequence.Key.RT ? (byte) 0xff : manual; }
}
