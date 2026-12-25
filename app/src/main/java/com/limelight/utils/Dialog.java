package com.limelight.utils;

import java.util.ArrayList;
import java.util.Iterator;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;

import com.limelight.R;

public class Dialog implements Runnable {
    private final String title;
    private final String message;
    private final Activity activity;
    private final Runnable runOnDismiss;

    // If non-null, this is a countdown dialog that runs this when the countdown elapses
    private final Runnable runOnCountdown;
    private int secondsRemaining;

    private AlertDialog alert;

    private static final ArrayList<Dialog> rundownDialogs = new ArrayList<>();

    private Dialog(Activity activity, String title, String message, Runnable runOnDismiss)
    {
        this(activity, title, message, runOnDismiss, null, 0);
    }

    private Dialog(Activity activity, String title, String message, Runnable runOnDismiss,
                   Runnable runOnCountdown, int countdownSeconds)
    {
        this.activity = activity;
        this.title = title;
        this.message = message;
        this.runOnDismiss = runOnDismiss;
        this.runOnCountdown = runOnCountdown;
        this.secondsRemaining = countdownSeconds;
    }

    // Only closes dialogs of the given activity, because an activity can be stopped after
    // the activity on top of it has already displayed a dialog of its own.
    public static void closeDialogs(Activity activity)
    {
        synchronized (rundownDialogs) {
            Iterator<Dialog> i = rundownDialogs.iterator();
            while (i.hasNext()) {
                Dialog dialog = i.next();
                if (dialog.activity == activity) {
                    i.remove();
                    if (dialog.alert.isShowing()) {
                        dialog.alert.dismiss();
                    }
                }
            }
        }
    }

    public static void displayDialog(final Activity activity, String title, String message, final boolean endAfterDismiss)
    {
        activity.runOnUiThread(new Dialog(activity, title, message, new Runnable() {
            @Override
            public void run() {
                if (endAfterDismiss) {
                    activity.finish();
                }
            }
        }));
    }

    public static void displayDialog(Activity activity, String title, String message, Runnable runOnDismiss)
    {
        activity.runOnUiThread(new Dialog(activity, title, message, runOnDismiss));
    }

    // Displays an error that ends the activity when it's canceled, unless the countdown
    // elapses first. In that case, runOnCountdown is invoked on the UI thread.
    public static void displayReconnectDialog(final Activity activity, String title, String message,
                                              int countdownSeconds, Runnable runOnCountdown)
    {
        activity.runOnUiThread(new Dialog(activity, title, message, new Runnable() {
            @Override
            public void run() {
                activity.finish();
            }
        }, runOnCountdown, countdownSeconds));
    }

    private String getMessageText() {
        if (runOnCountdown == null) {
            return message;
        }

        return message + "\n\n" + activity.getResources().getString(R.string.conn_reconnect_countdown, secondsRemaining);
    }

    private void startCountdown() {
        final Handler handler = new Handler(Looper.getMainLooper());
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                // Stop counting if the dialog was dismissed
                if (!alert.isShowing() || activity.isFinishing()) {
                    return;
                }

                secondsRemaining--;
                if (secondsRemaining > 0) {
                    alert.setMessage(getMessageText());
                    handler.postDelayed(this, 1000);
                    return;
                }

                synchronized (rundownDialogs) {
                    rundownDialogs.remove(Dialog.this);
                    alert.dismiss();
                }

                runOnCountdown.run();
            }
        }, 1000);
    }

    @Override
    public void run() {
        // If we're dying, don't bother creating a dialog
        if (activity.isFinishing())
            return;

        alert = new AlertDialog.Builder(activity).create();

        alert.setTitle(title);
        alert.setMessage(getMessageText());
        alert.setCancelable(false);
        alert.setCanceledOnTouchOutside(false);
 
        alert.setButton(AlertDialog.BUTTON_POSITIVE, activity.getResources().getText(
                runOnCountdown != null ? android.R.string.cancel : android.R.string.ok), new DialogInterface.OnClickListener() {
              public void onClick(DialogInterface dialog, int which) {
                  synchronized (rundownDialogs) {
                      rundownDialogs.remove(Dialog.this);
                      alert.dismiss();
                  }

                  runOnDismiss.run();
              }
        });
        alert.setButton(AlertDialog.BUTTON_NEUTRAL, activity.getResources().getText(R.string.help), new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface dialog, int which) {
                synchronized (rundownDialogs) {
                    rundownDialogs.remove(Dialog.this);
                    alert.dismiss();
                }

                runOnDismiss.run();

                HelpLauncher.launchTroubleshooting(activity);
            }
        });
        alert.setOnShowListener(new DialogInterface.OnShowListener(){

            @Override
            public void onShow(DialogInterface dialog) {
                if (runOnCountdown != null) {
                    // The user may still be pressing gamepad buttons when the stream dies,
                    // so don't let a stray press hit the Cancel button. It can still be
                    // reached by navigating to it.
                    View messageView = alert.findViewById(android.R.id.message);
                    if (messageView != null) {
                        messageView.setFocusable(true);
                        messageView.setFocusableInTouchMode(true);
                        messageView.requestFocus();
                    }
                    return;
                }

                // Set focus to the OK button by default
                Button button = alert.getButton(AlertDialog.BUTTON_POSITIVE);
                button.setFocusable(true);
                button.setFocusableInTouchMode(true);
                button.requestFocus();
            }
        });

        synchronized (rundownDialogs) {
            rundownDialogs.add(this);
            alert.show();
        }

        if (runOnCountdown != null) {
            startCountdown();
        }
    }

}
