/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.cdplayer;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.text.format.DateUtils;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageButton;
import android.widget.ListView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;

/** The tracks of the CD in the drive, and the buttons to play them. */
public class PlayerActivity extends Activity implements PlayerService.Listener, SeekBar.OnSeekBarChangeListener {

    private static final Disc NOTHING = new Disc(Disc.NO_DRIVE, new int[0][]);
    private static final String FILES_APP = "com.android.documentsui";

    private final Handler mMain = new Handler(Looper.getMainLooper());
    private final Runnable mAsk = this::ask;
    private final Runnable mTick = this::tick;
    private final Tracks mTracks = new Tracks();
    private HandlerThread mThread;
    private Handler mDrive;
    private Disc mDisc = NOTHING;
    private boolean mStarted;
    private boolean mSeeking;

    private ListView mList;
    private TextView mEmpty;
    private View mOpenFiles;
    private View mControls;
    private SeekBar mSeek;
    private TextView mTime;
    private TextView mDuration;
    private ImageButton mPlay;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.player);
        mList = findViewById(R.id.tracks);
        mEmpty = findViewById(R.id.message);
        mOpenFiles = findViewById(R.id.open_files);
        mControls = findViewById(R.id.controls);
        mSeek = findViewById(R.id.seek);
        mTime = findViewById(R.id.time);
        mDuration = findViewById(R.id.duration);
        mPlay = findViewById(R.id.play);
        mList.setAdapter(mTracks);
        mList.setOnItemClickListener((parent, view, position, id) ->
                PlayerService.play(this, mDisc, mDisc.tracks[position][1]));
        mSeek.setOnSeekBarChangeListener(this);
        mPlay.setOnClickListener(view -> playOrPause());
        findViewById(R.id.next).setOnClickListener(view -> {
            if (PlayerService.get() != null) {
                PlayerService.get().next();
            }
        });
        findViewById(R.id.previous).setOnClickListener(view -> {
            if (PlayerService.get() != null) {
                PlayerService.get().previous();
            }
        });
        mOpenFiles.setOnClickListener(view -> {
            final Intent files = getPackageManager().getLaunchIntentForPackage(FILES_APP);
            if (files != null) {
                startActivity(files);
            }
        });
        mThread = new HandlerThread("Drive");
        mThread.start();
        mDrive = new Handler(mThread.getLooper());
        setVolumeControlStream(android.media.AudioManager.STREAM_MUSIC);
        show();
    }

    @Override
    protected void onStart() {
        super.onStart();
        mStarted = true;
        PlayerService.setListener(this);
        mDrive.post(mAsk);
        show();
        tick();
    }

    @Override
    protected void onStop() {
        mStarted = false;
        PlayerService.setListener(null);
        mDrive.removeCallbacks(mAsk);
        mMain.removeCallbacks(mTick);
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        mThread.quitSafely();
        super.onDestroy();
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        menu.add(0, R.id.eject, 0, R.string.eject)
                .setIcon(R.drawable.ic_eject)
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        return true;
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        menu.findItem(R.id.eject).setVisible(mDisc.state != Disc.NO_DRIVE);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() != R.id.eject) {
            return super.onOptionsItemSelected(item);
        }
        if (PlayerService.get() != null) {
            PlayerService.get().end();
        }
        mDrive.post(() -> {
            char answer = 0;
            try {
                answer = Drive.eject();
            } catch (IOException e) {
                android.util.Log.e("X605FCdPlayer", "Cannot eject", e);
            }
            final int text = answer == Drive.BUSY ? R.string.eject_busy : R.string.eject_error;
            if (answer != Drive.EJECTED) {
                mMain.post(() -> Toast.makeText(this, text, Toast.LENGTH_LONG).show());
            }
            mDrive.removeCallbacks(mAsk);
            ask();
        });
        return true;
    }

    /** On the thread of the drive, every 2 seconds while the app is on the screen. */
    private void ask() {
        Disc disc = NOTHING;
        try {
            disc = Drive.getDisc();
        } catch (IOException | NumberFormatException e) {
            android.util.Log.e("X605FCdPlayer", "Cannot ask for the disc", e);
        }
        final Disc found = disc;
        mMain.post(() -> onDisc(found));
    }

    private void onDisc(Disc disc) {
        if (!mStarted) {
            return;
        }
        mDrive.removeCallbacks(mAsk);
        mDrive.postDelayed(mAsk, 2000);
        if (!disc.equals(mDisc)) {
            mDisc = disc;
            invalidateOptionsMenu();
            show();
        }
    }

    private void playOrPause() {
        final PlayerService player = PlayerService.get();
        if (player == null) {
            if (mDisc.tracks.length > 0) {
                PlayerService.play(this, mDisc, mDisc.tracks[0][1]);
            }
        } else if (player.isPlaying()) {
            player.pause();
        } else {
            player.resume();
        }
    }

    @Override
    public void onPlayerChanged() {
        show();
    }

    private int getMessage() {
        switch (mDisc.state) {
            case Disc.NO_DISC:
                return R.string.no_disc;
            case Disc.STARTING:
                return R.string.starting;
            case Disc.FILES:
                return R.string.files;
            default:
                return R.string.no_drive;
        }
    }

    private void show() {
        final boolean audio = mDisc.state == Disc.AUDIO;
        mList.setVisibility(audio ? View.VISIBLE : View.GONE);
        mControls.setVisibility(audio ? View.VISIBLE : View.GONE);
        mEmpty.setVisibility(audio && !PlayerService.hasError() ? View.GONE : View.VISIBLE);
        mEmpty.setText(audio ? R.string.play_error : getMessage());
        mOpenFiles.setVisibility(mDisc.state == Disc.FILES
                && getPackageManager().getLaunchIntentForPackage(FILES_APP) != null ? View.VISIBLE : View.GONE);
        final PlayerService player = PlayerService.get();
        final boolean playing = player != null && player.isPlaying();
        mPlay.setImageResource(playing ? R.drawable.ic_pause : R.drawable.ic_play);
        mPlay.setContentDescription(getString(playing ? R.string.pause : R.string.play));
        mTracks.notifyDataSetChanged();
        showTime();
    }

    private int getTrack() {
        final PlayerService player = PlayerService.get();
        return player == null ? -1 : mDisc.getTrackAt(player.getSector());
    }

    private void showTime() {
        final int track = getTrack();
        mSeek.setEnabled(track >= 0);
        if (mSeeking) {
            return;
        }
        final int sector = track < 0 ? 0 : PlayerService.get().getSector() - mDisc.tracks[track][1];
        mSeek.setMax(track < 0 ? 1 : mDisc.tracks[track][2] - 1);
        mSeek.setProgress(sector);
        mTime.setText(format(sector));
        mDuration.setText(format(track < 0 ? 0 : mDisc.tracks[track][2]));
    }

    private void tick() {
        showTime();
        mMain.removeCallbacks(mTick);
        mMain.postDelayed(mTick, 500);
    }

    private static String format(int sectors) {
        return DateUtils.formatElapsedTime(sectors / Disc.SECTORS_PER_SECOND);
    }

    @Override
    public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
        if (fromUser) {
            mTime.setText(format(progress));
        }
    }

    @Override
    public void onStartTrackingTouch(SeekBar bar) {
        mSeeking = true;
    }

    @Override
    public void onStopTrackingTouch(SeekBar bar) {
        mSeeking = false;
        final int track = getTrack();
        if (track >= 0) {
            PlayerService.get().seek(mDisc.tracks[track][1] + Math.min(bar.getProgress(), mDisc.tracks[track][2] - 1));
        }
    }

    private final class Tracks extends BaseAdapter {
        @Override
        public int getCount() {
            return mDisc.tracks.length;
        }

        @Override
        public Object getItem(int position) {
            return mDisc.tracks[position];
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View old, ViewGroup parent) {
            final View view = old != null ? old : getLayoutInflater().inflate(R.layout.track, parent, false);
            final TextView name = view.findViewById(R.id.name);
            name.setText(getString(R.string.track, mDisc.tracks[position][0]));
            ((TextView) view.findViewById(R.id.length)).setText(format(mDisc.tracks[position][2]));
            view.setActivated(position == getTrack());
            return view;
        }
    }
}
