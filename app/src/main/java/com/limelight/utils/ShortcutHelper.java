package com.limelight.utils;

import android.annotation.TargetApi;
import android.app.Activity;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.Bitmap;
import android.graphics.drawable.Icon;
import android.os.Build;

import com.limelight.R;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.NvApp;

import java.util.Collections;
import java.util.LinkedList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class ShortcutHelper {

    private static final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final ShortcutManager sm;
    private final Activity context;
    private final TvChannelHelper tvChannelHelper;

    public ShortcutHelper(Activity context) {
        this.context = context;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N_MR1) {
            sm = context.getSystemService(ShortcutManager.class);
        }
        else {
            sm = null;
        }
        this.tvChannelHelper = new TvChannelHelper(context);
    }

    @TargetApi(Build.VERSION_CODES.N_MR1)
    private void reapShortcutsForDynamicAdd() {
        List<ShortcutInfo> dynamicShortcuts = sm.getDynamicShortcuts();
        while (!dynamicShortcuts.isEmpty() && dynamicShortcuts.size() >= sm.getMaxShortcutCountPerActivity()) {
            ShortcutInfo maxRankShortcut = dynamicShortcuts.get(0);
            for (ShortcutInfo scut : dynamicShortcuts) {
                if (maxRankShortcut.getRank() < scut.getRank()) {
                    maxRankShortcut = scut;
                }
            }
            sm.removeDynamicShortcuts(Collections.singletonList(maxRankShortcut.getId()));
        }
    }

    @TargetApi(Build.VERSION_CODES.N_MR1)
    private List<ShortcutInfo> getAllShortcuts() {
        LinkedList<ShortcutInfo> list = new LinkedList<>();
        list.addAll(sm.getDynamicShortcuts());
        list.addAll(sm.getPinnedShortcuts());
        return list;
    }

    @TargetApi(Build.VERSION_CODES.N_MR1)
    private ShortcutInfo getInfoForId(String id) {
        List<ShortcutInfo> shortcuts = getAllShortcuts();

        for (ShortcutInfo info : shortcuts) {
            if (info.getId().equals(id)) {
                return info;
            }
        }

        return null;
    }

    @TargetApi(Build.VERSION_CODES.N_MR1)
    private boolean isExistingDynamicShortcut(String id) {
        for (ShortcutInfo si : sm.getDynamicShortcuts()) {
            if (si.getId().equals(id)) {
                return true;
            }
        }

        return false;
    }

    public void reportComputerShortcutUsed(final ComputerDetails computer) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N_MR1) {
            executor.execute(new Runnable() {
                @Override
                public void run() {
                    if (getInfoForId(computer.uuid) != null) {
                        sm.reportShortcutUsed(computer.uuid);
                    }
                }
            });
        }
    }

    public void reportGameLaunched(final ComputerDetails computer, final NvApp app) {
        executor.execute(new Runnable() {
            @Override
            public void run() {
                tvChannelHelper.createTvChannel(computer);
                tvChannelHelper.addGameToChannel(computer, app);
            }
        });
    }

    public void createAppViewShortcut(final ComputerDetails computer, final boolean forceAdd, final boolean newlyPaired) {
        executor.execute(new Runnable() {
            @Override
            public void run() {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N_MR1) {
                    ShortcutInfo sinfo = new ShortcutInfo.Builder(context, computer.uuid)
                            .setIntent(ServerHelper.createPcShortcutIntent(context, computer))
                            .setShortLabel(computer.name)
                            .setLongLabel(computer.name)
                            .setIcon(Icon.createWithResource(context, R.mipmap.ic_pc_scut))
                            .build();

                    ShortcutInfo existingSinfo = getInfoForId(computer.uuid);
                    if (existingSinfo != null) {
                        // Update in place
                        sm.updateShortcuts(Collections.singletonList(sinfo));
                        sm.enableShortcuts(Collections.singletonList(computer.uuid));
                    }

                    // Reap shortcuts to make space for this if it's new
                    // NOTE: This CAN'T be an else on the above if, because it's
                    // possible that we have an existing shortcut but it's not a dynamic one.
                    if (!isExistingDynamicShortcut(computer.uuid)) {
                        // To avoid a random carousel of shortcuts popping in and out based on polling status,
                        // we only add shortcuts if it's not at the limit or the user made a conscious action
                        // to interact with this PC.

                        if (forceAdd) {
                            // This should free an entry for us to add one below
                            reapShortcutsForDynamicAdd();
                        }

                        // We still need to check the maximum shortcut count even after reaping,
                        // because there's a possibility that it could be zero.
                        if (sm.getDynamicShortcuts().size() < sm.getMaxShortcutCountPerActivity()) {
                            // Add a shortcut if there is room
                            sm.addDynamicShortcuts(Collections.singletonList(sinfo));
                        }
                    }
                }

                if (newlyPaired) {
                    // Avoid hammering the channel API for each computer poll because it will throttle us
                    tvChannelHelper.createTvChannel(computer);
                    tvChannelHelper.requestChannelOnHomeScreen(computer);
                }
            }
        });
    }

    public void createAppViewShortcutForOnlineHost(ComputerDetails details) {
        createAppViewShortcut(details, false, false);
    }

    private String getShortcutIdForGame(ComputerDetails computer, NvApp app) {
        return computer.uuid + app.getAppId();
    }

    @TargetApi(Build.VERSION_CODES.O)
    public void createPinnedGameShortcut(final ComputerDetails computer, final NvApp app, final Bitmap iconBits, final Runnable onFailure) {
        executor.execute(new Runnable() {
            @Override
            public void run() {
                boolean pinned = false;
                if (sm.isRequestPinShortcutSupported()) {
                    Icon appIcon;

                    if (iconBits != null) {
                        appIcon = Icon.createWithAdaptiveBitmap(iconBits);
                    } else {
                        appIcon = Icon.createWithResource(context, R.mipmap.ic_pc_scut);
                    }

                    ShortcutInfo sInfo = new ShortcutInfo.Builder(context, getShortcutIdForGame(computer, app))
                        .setIntent(ServerHelper.createAppShortcutIntent(context, computer, app))
                        .setShortLabel(app.getAppName() + " (" + computer.name + ")")
                        .setIcon(appIcon)
                        .build();

                    pinned = sm.requestPinShortcut(sInfo, null);
                }

                if (!pinned && onFailure != null) {
                    context.runOnUiThread(onFailure);
                }
            }
        });
    }

    public void disableComputerShortcut(final ComputerDetails computer, final CharSequence reason) {
        executor.execute(new Runnable() {
            @Override
            public void run() {
                tvChannelHelper.deleteChannel(computer);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N_MR1) {
                    // Delete the computer shortcut itself
                    if (getInfoForId(computer.uuid) != null) {
                        sm.disableShortcuts(Collections.singletonList(computer.uuid), reason);
                    }

                    // Delete all associated app shortcuts too
                    List<ShortcutInfo> shortcuts = getAllShortcuts();
                    LinkedList<String> appShortcutIds = new LinkedList<>();
                    for (ShortcutInfo info : shortcuts) {
                        if (info.getId().startsWith(computer.uuid)) {
                            appShortcutIds.add(info.getId());
                        }
                    }
                    sm.disableShortcuts(appShortcutIds, reason);
                }
            }
        });
    }

    public void disableAppShortcut(final ComputerDetails computer, final NvApp app, final CharSequence reason) {
        executor.execute(new Runnable() {
            @Override
            public void run() {
                tvChannelHelper.deleteProgram(computer, app);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N_MR1) {
                    String id = getShortcutIdForGame(computer, app);
                    if (getInfoForId(id) != null) {
                        sm.disableShortcuts(Collections.singletonList(id), reason);
                    }
                }
            }
        });
    }

    public void enableAppShortcut(final ComputerDetails computer, final NvApp app) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N_MR1) {
            executor.execute(new Runnable() {
                @Override
                public void run() {
                    String id = getShortcutIdForGame(computer, app);
                    if (getInfoForId(id) != null) {
                        sm.enableShortcuts(Collections.singletonList(id));
                    }
                }
            });
        }
    }
}
