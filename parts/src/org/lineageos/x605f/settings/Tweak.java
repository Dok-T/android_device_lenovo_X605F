/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.settings;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemProperties;
import android.util.Log;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * A setting of the kernel. Its value is stored in the property persist.x605f.KEY, and init.x605f.settings.rc writes it
 * to the kernel, at once and after each boot. While the property is empty, the kernel keeps its own value.
 */
final class Tweak {

    enum Kind { CHOICE, RANGE, SWITCH }

    /** How to show a number of the kernel. */
    enum Unit { NONE, KILOHERTZ, HERTZ, MEGAHERTZ, MILLISECONDS, MICROSECONDS, PERCENT, KILOBYTES, MICROAMPS, RATIO, HUE }

    private static final String TAG = "X605FSettings";
    static final String PROPERTY = "persist.x605f.";

    private static final String CPU = "/sys/devices/system/cpu/";
    private static final String CPU0 = CPU + "cpu0/cpufreq/";
    private static final String SCHEDUTIL = CPU + "cpufreq/schedutil/";
    private static final String GPU = "/sys/class/kgsl/kgsl-3d0/";
    private static final String TOP_APP = "/dev/stune/top-app/schedtune.";
    private static final String KCAL = "/sys/devices/platform/kcal_ctrl.0/";
    private static final String STORAGE = "/sys/block/mmcblk0/queue/";
    private static final String VM = "/proc/sys/vm/";
    private static final String TCP = "/proc/sys/net/ipv4/";

    /** Time for init to write the default value before the property becomes empty. */
    private static final long CLEAR_DELAY_MS = 2000;
    private static final Handler HANDLER = new Handler(Looper.getMainLooper());

    private static final List<Tweak> ALL = new ArrayList<>();

    // All the cores share one clock
    static final Tweak CPU_MAX = choice("cpu_max", R.string.speed_max, CPU0 + "scaling_max_freq", Unit.KILOHERTZ)
            .optionsFrom(CPU0 + "scaling_available_frequencies");
    static final Tweak CPU_MIN = choice("cpu_min", R.string.speed_min, CPU0 + "scaling_min_freq", Unit.KILOHERTZ)
            .optionsFrom(CPU0 + "scaling_available_frequencies");
    static final Tweak CPU_GOVERNOR = choice("cpu_governor", R.string.governor, CPU0 + "scaling_governor", Unit.NONE)
            .optionsFrom(CPU0 + "scaling_available_governors");
    static final Tweak CPU_CORES = choice("cpu_cores", R.string.cores, CPU + "online", Unit.NONE)
            .options("2", "4", "6", "8");
    static final Tweak TOUCH_BOOST = choice("touch_boost", R.string.touch_boost, CPU + "cpu_boost/input_boost_freq",
            Unit.KILOHERTZ).optionsFrom(CPU0 + "scaling_available_frequencies").withOff();
    static final Tweak TOUCH_BOOST_MS = range("touch_boost_ms", R.string.touch_boost_ms,
            CPU + "cpu_boost/input_boost_ms", Unit.MILLISECONDS, 40, 1000, 20);
    static final Tweak APP_BOOST = range("app_boost", R.string.app_boost, TOP_APP + "boost", Unit.PERCENT, 0, 50, 1);
    static final Tweak PREFER_IDLE = onOff("prefer_idle", R.string.prefer_idle, TOP_APP + "prefer_idle");
    static final Tweak RATE_UP = range("rate_up", R.string.rate_up, SCHEDUTIL + "up_rate_limit_us", Unit.MICROSECONDS,
            0, 20000, 500);
    static final Tweak RATE_DOWN = range("rate_down", R.string.rate_down, SCHEDUTIL + "down_rate_limit_us",
            Unit.MICROSECONDS, 0, 60000, 1000);
    static final Tweak HISPEED_LOAD = range("hispeed_load", R.string.hispeed_load, SCHEDUTIL + "hispeed_load",
            Unit.PERCENT, 40, 100, 1);
    static final Tweak HISPEED_FREQ = choice("hispeed_freq", R.string.hispeed_freq, SCHEDUTIL + "hispeed_freq",
            Unit.KILOHERTZ).optionsFrom(CPU0 + "scaling_available_frequencies");

    static final Tweak GPU_MAX = choice("gpu_max", R.string.speed_max, GPU + "max_gpuclk", Unit.HERTZ)
            .optionsFrom(GPU + "gpu_available_frequencies");
    static final Tweak GPU_MIN = choice("gpu_min", R.string.speed_min, GPU + "min_clock_mhz", Unit.MEGAHERTZ)
            .optionsFrom(GPU + "gpu_available_frequencies").dividedBy(1000000);
    // The kernel also lists the governors of the memory bus, which do not work here
    static final Tweak GPU_GOVERNOR = choice("gpu_governor", R.string.governor, GPU + "devfreq/governor", Unit.NONE)
            .optionsFrom(GPU + "devfreq/available_governors")
            .only("msm-adreno-tz", "simple_ondemand", "performance", "powersave");
    static final Tweak GPU_IDLE = range("gpu_idle", R.string.gpu_idle, GPU + "idle_timer", Unit.MILLISECONDS,
            20, 500, 10);
    static final Tweak GPU_AWAKE = onOff("gpu_awake", R.string.gpu_awake, GPU + "force_no_nap");

    static final Tweak SWAPPINESS = range("swappiness", 0, VM + "swappiness", Unit.NONE, 0, 100, 5);
    static final Tweak CACHE_PRESSURE = range("cache_pressure", 0, VM + "vfs_cache_pressure", Unit.NONE, 10, 200, 5);
    static final Tweak PAGE_CLUSTER = range("page_cluster", 0, VM + "page-cluster", Unit.NONE, 0, 3, 1);
    static final Tweak WATERMARK = range("watermark", 0, VM + "watermark_scale_factor", Unit.NONE, 10, 300, 10);
    static final Tweak DIRTY = range("dirty", 0, VM + "dirty_ratio", Unit.PERCENT, 5, 60, 1);
    static final Tweak DIRTY_BACKGROUND = range("dirty_background", 0, VM + "dirty_background_ratio", Unit.PERCENT,
            1, 30, 1);
    static final Tweak IO_SCHEDULER = choice("io_scheduler", R.string.io_scheduler, STORAGE + "scheduler", Unit.NONE)
            .optionsFrom(STORAGE + "scheduler");
    static final Tweak READ_AHEAD = choice("read_ahead", R.string.read_ahead, STORAGE + "read_ahead_kb",
            Unit.KILOBYTES).options("64", "128", "256", "512", "1024", "2048");
    static final Tweak REQUESTS = choice("nr_requests", R.string.nr_requests, STORAGE + "nr_requests", Unit.NONE)
            .options("32", "64", "128", "256", "512");
    static final Tweak TCP_CONTROL = choice("tcp", R.string.tcp, TCP + "tcp_congestion_control", Unit.NONE)
            .optionsFrom(TCP + "tcp_available_congestion_control");

    // A dark screen would hide this app: keep half of each colour
    static final Tweak RED = range("kcal", R.string.red, KCAL + "kcal", Unit.RATIO, 128, 256, 4).part(0).neutral(256);
    static final Tweak GREEN = range("kcal", R.string.green, KCAL + "kcal", Unit.RATIO, 128, 256, 4).part(1)
            .neutral(256);
    static final Tweak BLUE = range("kcal", R.string.blue, KCAL + "kcal", Unit.RATIO, 128, 256, 4).part(2)
            .neutral(256);
    static final Tweak SATURATION = range("kcal_sat", R.string.saturation, KCAL + "kcal_sat", Unit.RATIO, 224, 383, 1)
            .neutral(255);
    static final Tweak CONTRAST = range("kcal_cont", R.string.contrast, KCAL + "kcal_cont", Unit.RATIO, 192, 320, 1)
            .neutral(255);
    static final Tweak BRIGHTNESS = range("kcal_val", R.string.brightness, KCAL + "kcal_val", Unit.RATIO, 192, 320, 1)
            .neutral(255);
    static final Tweak HUE = range("kcal_hue", R.string.hue, KCAL + "kcal_hue", Unit.HUE, 0, 1536, 8).neutral(0);

    // Millivolts. Lenovo uses 2800 for this motor: do not go higher.
    static final Tweak VIBRATION = range("vibration", R.string.vibration, "/sys/class/leds/vibrator/vmax_mv",
            Unit.RATIO, 1120, 2800, 140).neutral(2800);

    // The kernel takes any value here, even above its own limit: getMax() keeps that limit
    static final Tweak CHARGE_CURRENT = range("charge_current", R.string.charge_current,
            "/sys/class/power_supply/battery/constant_charge_current_max", Unit.MICROAMPS, 500000, 3000000, 100000);

    static {
        CPU_MAX.mOther = CPU_MIN;
        CPU_MIN.mOther = CPU_MAX;
        CPU_MAX.mIsMax = true;
        GPU_MAX.mOther = GPU_MIN;
        GPU_MIN.mOther = GPU_MAX;
        GPU_MAX.mIsMax = true;
    }

    private final String mKey;
    private final int mTitle;
    private final String mPath;
    private final Kind mKind;
    private final Unit mUnit;
    private int mMin;
    private int mMax;
    private int mStep;
    private int mNeutral = -1;
    private int mPart = -1;
    private String mOptionsPath;
    private List<String> mOptions = Collections.emptyList();
    private List<String> mAllowed;
    private int mDivider = 1;
    private boolean mOff;
    private Tweak mOther;
    private boolean mIsMax;

    private Tweak(String key, int title, String path, Kind kind, Unit unit) {
        mKey = key;
        mTitle = title;
        mPath = path;
        mKind = kind;
        mUnit = unit;
        ALL.add(this);
    }

    private static Tweak choice(String key, int title, String path, Unit unit) {
        return new Tweak(key, title, path, Kind.CHOICE, unit);
    }

    private static Tweak onOff(String key, int title, String path) {
        return new Tweak(key, title, path, Kind.SWITCH, Unit.NONE);
    }

    private static Tweak range(String key, int title, String path, Unit unit, int min, int max, int step) {
        final Tweak tweak = new Tweak(key, title, path, Kind.RANGE, unit);
        tweak.mMin = min;
        tweak.mMax = max;
        tweak.mStep = step;
        return tweak;
    }

    private Tweak options(String... options) {
        mOptions = Arrays.asList(options);
        return this;
    }

    private Tweak optionsFrom(String path) {
        mOptionsPath = path;
        return this;
    }

    private Tweak only(String... allowed) {
        mAllowed = Arrays.asList(allowed);
        return this;
    }

    private Tweak dividedBy(int divider) {
        mDivider = divider;
        return this;
    }

    private Tweak withOff() {
        mOff = true;
        return this;
    }

    /** Value without effect. Without it, the default is what the kernel had before the first change. */
    private Tweak neutral(int neutral) {
        mNeutral = neutral;
        return this;
    }

    /** One of the numbers of a file that holds several. */
    private Tweak part(int part) {
        mPart = part;
        return this;
    }

    static List<Tweak> getAll() {
        return Collections.unmodifiableList(ALL);
    }

    /** Unique, unlike the property key. */
    String getId() {
        return mPart < 0 ? mKey : mKey + mPart;
    }

    Kind getKind() {
        return mKind;
    }

    /** Settings without a translated title show the name that the kernel documentation uses. */
    String getTitle(Context context) {
        return mTitle == 0 ? mPath.substring(mPath.lastIndexOf('/') + 1) : context.getString(mTitle);
    }

    int getMin() {
        return mMin;
    }

    int getStep() {
        return mStep;
    }

    int getMax(Context context) {
        if (this != CHARGE_CURRENT) {
            return mMax;
        }
        final long limit = toNumber(getDefault(context));
        return limit <= mMin ? mMin : (int) Math.min(mMax, limit);
    }

    /** False if the running kernel does not have this setting. */
    boolean isAvailable() {
        return KernelFile.exists(mPath) && (mKind != Kind.CHOICE || getOptions().size() > 1);
    }

    /** Values of a choice, numbers in ascending order. */
    List<String> getOptions() {
        final List<String> options = new ArrayList<>();
        if (mOptionsPath == null) {
            options.addAll(mOptions);
            return options;
        }
        for (String word : KernelFile.readWords(mOptionsPath)) {
            // The kernel writes for example "noop [deadline] bfq"
            String option = word.replaceAll("[\\[\\]]", "");
            final long number = toNumber(option);
            if (mDivider > 1) {
                option = String.valueOf(number / mDivider);
            }
            if (!options.contains(option) && (mAllowed == null || mAllowed.contains(option))) {
                options.add(option);
            }
        }
        if (mUnit != Unit.NONE) {
            Collections.sort(options, (a, b) -> Long.compare(toNumber(a), toNumber(b)));
        }
        if (mOff && !options.isEmpty()) {
            options.add(0, "0");
        }
        return options;
    }

    /** The largest number of a choice that is not above a limit. */
    String getOptionUpTo(long limit) {
        final List<String> options = getOptions();
        String best = options.isEmpty() ? "" : options.get(0);
        for (String option : options) {
            if (toNumber(option) <= limit) {
                best = option;
            }
        }
        return best;
    }

    private static long toNumber(String text) {
        try {
            return Long.parseLong(text);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private String readKernel() {
        if (this == CPU_CORES) {
            return String.valueOf(countCores(KernelFile.read(mPath)));
        }
        final String line = KernelFile.read(mPath);
        if (mOptionsPath != null && mOptionsPath.equals(mPath)) {
            final int start = line.indexOf('[');
            final int end = line.indexOf(']');
            return start >= 0 && end > start ? line.substring(start + 1, end) : line;
        }
        if (this == TOUCH_BOOST) {
            // "0:1036800 1:1036800 ..."
            return line.replaceAll("^\\d+:(\\d+).*", "$1");
        }
        return getPart(line);
    }

    /** "0-3,6" is five cores. */
    static int countCores(String ranges) {
        int count = 0;
        for (String range : ranges.split(",")) {
            final String[] ends = range.trim().split("-");
            final long first = toNumber(ends[0]);
            final long last = toNumber(ends[ends.length - 1]);
            if (first >= 0 && last >= first) {
                count += (int) (last - first + 1);
            }
        }
        return count;
    }

    private String getPart(String line) {
        if (mPart < 0) {
            return line;
        }
        final String[] parts = line.split("\\s+");
        return mPart < parts.length ? parts[mPart] : String.valueOf(mNeutral);
    }

    private String getProperty() {
        return SystemProperties.get(PROPERTY + mKey, "");
    }

    /** What the user chose, or what the kernel has. */
    String getValue() {
        final String property = getProperty();
        return property.isEmpty() ? readKernel() : getPart(property);
    }

    String getDefault(Context context) {
        if (mNeutral >= 0) {
            return String.valueOf(mNeutral);
        }
        final String saved = Preferences.get(context).getString(defaultKey(), "");
        return saved.isEmpty() ? readKernel() : saved;
    }

    private String defaultKey() {
        return "default_" + getId();
    }

    boolean isChanged(Context context) {
        return !getProperty().isEmpty() && !getValue().equals(getDefault(context));
    }

    boolean set(Context context, String value) {
        if (mOther != null && mOther.isAvailable()) {
            makeRoom(context, value);
        }
        if (mNeutral < 0 && getProperty().isEmpty()) {
            Preferences.get(context).edit().putString(defaultKey(), readKernel()).commit();
        }
        if (this == CHARGE_CURRENT) {
            Preferences.get(context).edit().putString(Preferences.CHARGE_CURRENT, value).commit();
        }
        return write(value);
    }

    /** The kernel refuses a minimum above the maximum: move the other end first. */
    private void makeRoom(Context context, String value) {
        final long wanted = toMegahertz(value);
        final long other = mOther.toMegahertz(mOther.getValue());
        if (mIsMax ? other <= wanted : other >= wanted) {
            return;
        }
        for (String option : mOther.getOptions()) {
            if (mOther.toMegahertz(option) == wanted) {
                mOther.set(context, option);
            }
        }
    }

    private long toMegahertz(String value) {
        final long number = toNumber(value);
        return mUnit == Unit.HERTZ ? number / 1000000 : mUnit == Unit.KILOHERTZ ? number / 1000 : number;
    }

    private boolean write(String value) {
        HANDLER.removeCallbacksAndMessages(mKey);
        String text = value;
        if (mPart >= 0) {
            final String[] parts = {"256", "256", "256"};
            final String[] current = getProperty().split("\\s+");
            if (current.length == parts.length) {
                System.arraycopy(current, 0, parts, 0, parts.length);
            }
            parts[mPart] = value;
            text = String.join(" ", parts);
        }
        return setProperty(PROPERTY + mKey, text);
    }

    /** Back to the value of the kernel, which then keeps control of this setting. */
    void reset(Context context) {
        if (getProperty().isEmpty()) {
            return;
        }
        if (mPart >= 0) {
            setProperty(PROPERTY + mKey, "256 256 256");
        } else {
            write(getDefault(context));
        }
        final SharedPreferences preferences = Preferences.get(context);
        if (this == CHARGE_CURRENT) {
            preferences.edit().remove(Preferences.CHARGE_CURRENT).commit();
        }
        HANDLER.removeCallbacksAndMessages(mKey);
        HANDLER.postAtTime(() -> {
            setProperty(PROPERTY + mKey, "");
            preferences.edit().remove(defaultKey()).apply();
        }, mKey, android.os.SystemClock.uptimeMillis() + CLEAR_DELAY_MS);
    }

    /**
     * Before init applies the settings at boot, the kernel still has its own charging limit. It changes with the kernel
     * that is installed, and is lower while the battery is cold: respect it, but keep the choice for the next boots.
     */
    static void checkChargeCurrent(Context context) {
        final Tweak tweak = CHARGE_CURRENT;
        if (tweak.getProperty().isEmpty() || !tweak.isAvailable()) {
            return;
        }
        final String limit = tweak.readKernel();
        if (toNumber(limit) <= 0) {
            return;
        }
        final String chosen = Preferences.get(context).getString(Preferences.CHARGE_CURRENT, tweak.getProperty());
        Preferences.get(context).edit()
                .putString(tweak.defaultKey(), limit)
                .putString(Preferences.CHARGE_CURRENT, chosen)
                .commit();
        tweak.write(toNumber(chosen) > toNumber(limit) ? limit : chosen);
    }

    static boolean setProperty(String property, String value) {
        try {
            SystemProperties.set(property, value);
            return true;
        } catch (RuntimeException e) {
            Log.e(TAG, "Cannot set " + property, e);
            return false;
        }
    }

    String format(Context context, String value) {
        final long number = toNumber(value);
        if (mKind == Kind.SWITCH) {
            return context.getString(number == 0 ? R.string.off : R.string.on);
        }
        if (mOff && number == 0) {
            return context.getString(R.string.off);
        }
        switch (mUnit) {
            case KILOHERTZ:
            case HERTZ:
            case MEGAHERTZ:
                return number < 0 ? value : toMegahertz(value) + "\u00a0MHz";
            case MILLISECONDS:
                return value + "\u00a0ms";
            case MICROSECONDS:
                return NumberFormat.getInstance().format(number / 1000f) + "\u00a0ms";
            case KILOBYTES:
                return value + "\u00a0kB";
            case MICROAMPS:
                return number / 1000 + "\u00a0mA";
            case PERCENT:
                return NumberFormat.getPercentInstance().format(number / 100f);
            case RATIO:
                return NumberFormat.getPercentInstance().format((float) number / mNeutral);
            case HUE:
                return Math.round(number * 360f / 1536) + "°";
            default:
                return value;
        }
    }
}
