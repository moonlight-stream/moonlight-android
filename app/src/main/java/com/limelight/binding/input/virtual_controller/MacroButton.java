package com.limelight.binding.input.virtual_controller;

import android.content.Context;
import android.view.MotionEvent;

final class MacroButton extends DigitalButton {
    private int owner = MotionEvent.INVALID_POINTER_ID;

    MacroButton(VirtualController controller, Context context) {
        super(controller, EID_MACRO, EID_MACRO, context);
        setText("M");
        setContentDescription(context.getString(com.limelight.R.string.macro_title));
    }

    @Override public boolean onElementTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                owner = event.getPointerId(0);
                setPressed(true);
                invalidate();
                virtualController.startMacro();
                break;
            case MotionEvent.ACTION_MOVE:
                int index = event.findPointerIndex(owner);
                if (index >= 0 && !inRange(getX() + event.getX(index), getY() + event.getY(index))) {
                    virtualController.stopMacro();
                }
                break;
            case MotionEvent.ACTION_POINTER_UP:
                if (event.getPointerId(event.getActionIndex()) != owner) break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                virtualController.stopMacro();
                break;
        }
        return true;
    }

    void clearTouch() {
        owner = MotionEvent.INVALID_POINTER_ID;
        setPressed(false);
        invalidate();
    }
}
