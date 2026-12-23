/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.settings;

import android.app.Fragment;
import android.content.res.Configuration;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.GridLayout;
import android.widget.TextView;

import java.text.NumberFormat;
import java.util.EnumMap;
import java.util.Map;
import java.util.function.IntFunction;

/** Speeds, loads and temperatures, updated each second. */
public class MonitorFragment extends Fragment {

    private static final long PERIOD_MS = 1000;
    private static final int COLUMN_DP = 360;

    private enum Graph {
        CPU(R.string.cpu_page, 0, 100, MonitorFragment::toPercent),
        GPU(R.string.gpu_page, 0, 100, MonitorFragment::toPercent),
        CPU_TEMPERATURE(R.string.cpu_temperature, 200, 1000, MonitorFragment::toDegrees),
        GPU_TEMPERATURE(R.string.gpu_temperature, 200, 1000, MonitorFragment::toDegrees),
        MEMORY(R.string.memory, 0, 100, MonitorFragment::toPercent),
        BATTERY(R.string.battery_temperature_title, 100, 600, MonitorFragment::toDegrees);

        final int title;
        final int min;
        final int max;
        final IntFunction<String> format;

        Graph(int title, int min, int max, IntFunction<String> format) {
            this.title = title;
            this.min = min;
            this.max = max;
            this.format = format;
        }
    }

    /** They stay while the user turns the tablet. */
    private final Map<Graph, Sensors.History> mHistories = new EnumMap<>(Graph.class);
    private final Map<Graph, View> mCards = new EnumMap<>(Graph.class);
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private HandlerThread mThread;
    private Handler mReaderHandler;
    private Sensors.Reader mReader;
    private TextView mCores;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setRetainInstance(true);
        for (Graph graph : Graph.values()) {
            mHistories.put(graph, new Sensors.History());
        }
    }

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        final View root = inflater.inflate(R.layout.monitor, container, false);
        final GridLayout grid = root.findViewById(R.id.graphs);
        final Configuration screen = getResources().getConfiguration();
        grid.setColumnCount(Math.max(1, Math.min(3, screen.screenWidthDp / COLUMN_DP)));
        for (Graph graph : Graph.values()) {
            final View card = inflater.inflate(R.layout.graph, grid, false);
            final GridLayout.LayoutParams params = (GridLayout.LayoutParams) card.getLayoutParams();
            params.width = 0;
            params.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f);
            card.<TextView>findViewById(R.id.title).setText(graph.title);
            final GraphView view = card.findViewById(R.id.graph);
            view.setScale(graph.min, graph.max, graph.format);
            view.setHistory(mHistories.get(graph));
            // A sensor can be missing
            card.setVisibility(mHistories.get(graph).size() == 0 ? View.GONE : View.VISIBLE);
            grid.addView(card);
            mCards.put(graph, card);
        }
        mCores = root.findViewById(R.id.cores);
        return root;
    }

    @Override
    public void onStart() {
        super.onStart();
        getActivity().setTitle(R.string.monitor);
        // Some sensors take several milliseconds
        mThread = new HandlerThread("sensors");
        mThread.start();
        mReaderHandler = new Handler(mThread.getLooper());
        mReaderHandler.post(this::read);
    }

    @Override
    public void onStop() {
        super.onStop();
        mThread.quit();
        mHandler.removeCallbacksAndMessages(null);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        mCards.clear();
        mCores = null;
    }

    private void read() {
        if (mReader == null) {
            // The first loads would be those since the boot
            mReader = new Sensors.Reader();
            mReader.read();
        } else {
            final Sensors sensors = mReader.read();
            mHandler.post(() -> show(sensors));
        }
        mReaderHandler.postDelayed(this::read, PERIOD_MS);
    }

    private void show(Sensors sensors) {
        if (mCores == null) {
            return;
        }
        int fastest = 0;
        for (int speed : sensors.coreSpeeds) {
            fastest = Math.max(fastest, speed);
        }
        update(Graph.CPU, sensors.cpuLoad, fastest + "\u00a0MHz");
        update(Graph.GPU, sensors.gpuLoad, sensors.gpuSpeed < 0 ? "" : sensors.gpuSpeed + "\u00a0MHz");
        update(Graph.CPU_TEMPERATURE, sensors.cpuTemperature, "");
        update(Graph.GPU_TEMPERATURE, sensors.gpuTemperature, "");
        update(Graph.MEMORY, sensors.memoryUse, sensors.memorySize + "\u00a0MB");
        update(Graph.BATTERY, sensors.batteryTemperature, sensors.caseTemperature < 0 ? ""
                : getString(R.string.case_temperature, toDegrees(sensors.caseTemperature)));
        mCores.setText(getCores(sensors));
    }

    private void update(Graph graph, int value, String detail) {
        if (value == Sensors.UNKNOWN) {
            return;
        }
        final Sensors.History history = mHistories.get(graph);
        history.add(value);
        final View card = mCards.get(graph);
        card.setVisibility(View.VISIBLE);
        card.<TextView>findViewById(R.id.value).setText(graph.format.apply(value));
        card.<TextView>findViewById(R.id.detail).setText(detail);
        final GraphView view = card.findViewById(R.id.graph);
        view.setHistory(history);
        view.setContentDescription(getString(graph.title) + " " + graph.format.apply(value));
    }

    /** One line for each core, for example "3: 1804 MHz, 42%". */
    private String getCores(Sensors sensors) {
        final StringBuilder text = new StringBuilder();
        for (int core = 0; core < Sensors.CORES; core++) {
            text.append(core == 0 ? "" : "\n").append(core + 1).append(": ");
            if (sensors.coreSpeeds[core] == 0) {
                text.append(getString(R.string.off));
            } else {
                text.append(sensors.coreSpeeds[core]).append("\u00a0MHz");
                if (sensors.cpuLoad != Sensors.UNKNOWN) {
                    text.append(", ").append(toPercent(sensors.coreLoads[core]));
                }
            }
        }
        return text.toString();
    }

    private static String toPercent(int value) {
        return NumberFormat.getPercentInstance().format(value / 100f);
    }

    private static String toDegrees(int tenths) {
        return Math.round(tenths / 10f) + "\u00a0°C";
    }
}
