/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.usbtools;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** The label, the color, the shape and the action of a control. */
final class ControlDialog {

    private static final int[] TYPE_NAMES = {R.string.type_button, R.string.type_toggle, R.string.type_steps,
            R.string.type_knob, R.string.type_fader, R.string.type_wheel, R.string.type_jog, R.string.type_stick,
            R.string.type_cross, R.string.type_piano, R.string.type_xy, R.string.type_trackpad, R.string.type_tilt,
            R.string.type_fret, R.string.type_text, R.string.type_scale};

    // The kinds of action, in the order of KIND_NAMES
    private static final String[] KINDS = {"key", "mouse", "pad", "note", "cc", "daw", "obs", ""};
    private static final int[] KIND_NAMES = {R.string.kind_key, R.string.kind_mouse, R.string.kind_pad,
            R.string.kind_note, R.string.kind_cc, R.string.kind_daw, R.string.kind_obs, R.string.kind_other};
    private static final int OTHER = KINDS.length - 1;

    private final Activity mActivity;
    private final Control mControl;
    private final String mProtocol;
    private final Spinner mType;
    private final Spinner mKind;
    private final LinearLayout mAction;
    private final EditText mLabel;
    private int mColor;
    /** What the action is now, from the views of mAction. */
    private Reader mReader;

    private interface Reader {
        String read();
    }

    static void show(Activity activity, String protocol, Control control, Runnable onDone) {
        if (control != null) {
            new ControlDialog(activity, protocol, control, onDone);
        }
    }

    private ControlDialog(Activity activity, String protocol, Control control, Runnable onDone) {
        mActivity = activity;
        mControl = control;
        mProtocol = protocol;
        mColor = control.color;
        final LinearLayout page = new LinearLayout(activity);
        page.setOrientation(LinearLayout.VERTICAL);
        final int side = dp(24);
        page.setPadding(side, dp(8), side, 0);

        mType = createSpinner(getNames(TYPE_NAMES), Arrays.asList(Control.TYPES).indexOf(control.type));
        addRow(page, R.string.control_type, mType);
        mLabel = new EditText(activity);
        mLabel.setInputType(InputType.TYPE_CLASS_TEXT);
        mLabel.setText(control.label);
        addRow(page, R.string.control_label, mLabel);
        addRow(page, R.string.control_color, createColors());
        mKind = createSpinner(getNames(KIND_NAMES), getKind(control.action));
        addRow(page, R.string.control_action, mKind);
        mAction = new LinearLayout(activity);
        mAction.setOrientation(LinearLayout.VERTICAL);
        page.addView(mAction);

        fill(mKind.getSelectedItemPosition());
        mKind.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            private int mOld = mKind.getSelectedItemPosition();

            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                // Also called when the dialog opens
                if (position != mOld) {
                    mOld = position;
                    fill(position);
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });

        final ScrollView scroll = new ScrollView(activity);
        scroll.addView(page);
        new AlertDialog.Builder(activity)
                .setTitle(R.string.edit_change)
                .setView(scroll)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.edit_done, (dialog, which) -> {
                    control.type = Control.TYPES[mType.getSelectedItemPosition()];
                    control.label = mLabel.getText().toString().trim();
                    control.color = mColor;
                    control.action = mReader.read();
                    onDone.run();
                }).show();
    }

    private int dp(float size) {
        return Math.round(size * mActivity.getResources().getDisplayMetrics().density);
    }

    private List<String> getNames(int[] names) {
        final List<String> result = new ArrayList<>();
        for (int name : names) {
            result.add(mActivity.getString(name));
        }
        return result;
    }

    private Spinner createSpinner(List<String> items, int selected) {
        final Spinner spinner = new Spinner(mActivity);
        final ArrayAdapter<String> adapter = new ArrayAdapter<>(mActivity, android.R.layout.simple_spinner_item, items);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        spinner.setSelection(Math.max(0, selected));
        return spinner;
    }

    private void addRow(LinearLayout page, int title, View view) {
        final LinearLayout row = new LinearLayout(mActivity);
        row.setMinimumHeight(dp(48));
        final TextView text = new TextView(mActivity);
        text.setText(title);
        text.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.addView(text, new LinearLayout.LayoutParams(dp(120), ViewGroup.LayoutParams.MATCH_PARENT));
        row.addView(view, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        view.setContentDescription(view instanceof EditText ? null : mActivity.getString(title));
        page.addView(row);
    }

    private View createColors() {
        final LinearLayout row = new LinearLayout(mActivity);
        final String[] names = mActivity.getResources().getStringArray(R.array.color_names);
        for (int i = 0; i < SurfaceView.COLORS.length; i++) {
            final int color = i;
            final View view = new View(mActivity);
            final GradientDrawable shape = new GradientDrawable();
            shape.setColor(SurfaceView.COLORS[i]);
            shape.setCornerRadius(dp(6));
            view.setBackground(shape);
            view.setContentDescription(names[i]);
            view.setOnClickListener(v -> {
                mColor = color;
                markColor(row);
            });
            final LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(0, dp(40), 1);
            place.setMargins(dp(3), dp(4), dp(3), dp(4));
            row.addView(view, place);
        }
        markColor(row);
        return row;
    }

    private void markColor(LinearLayout row) {
        for (int i = 0; i < row.getChildCount(); i++) {
            final View view = row.getChildAt(i);
            ((GradientDrawable) view.getBackground()).setStroke(dp(3), i == mColor ? 0xff80868b : 0);
            view.setAlpha(i == mColor ? 1 : 0.6f);
            view.setSelected(i == mColor);
        }
    }

    private static int getKind(String action) {
        if (action.indexOf('|') < 0 && action.indexOf('=', action.indexOf(':') + 2) < 0) {
            for (int i = 0; i < OTHER; i++) {
                if (action.startsWith(KINDS[i] + ":")) {
                    return i;
                }
            }
        }
        return OTHER;
    }

    // One set of views for each kind of action

    private void fill(int kind) {
        mAction.removeAllViews();
        final String old = mControl.action;
        final String value = getKind(old) == kind ? Player.getValue(old) : "";
        switch (KINDS[kind]) {
            case "key":
                fillKey(value);
                break;
            case "mouse":
                fillChoice("mouse:", value, Arrays.asList("left", "right", "middle", "back", "forward", "wheel", "wheelup",
                        "wheeldown", "move"));
                break;
            case "pad":
                final List<String> names = new ArrayList<>(Arrays.asList(Player.getPadNames()));
                names.addAll(Arrays.asList("left", "right", "lx", "ly", "rx", "ry", "lt", "rt", "whammy", "star", "-star"));
                fillChoice("pad:", value, names);
                break;
            case "note":
                fillMidi("note:", R.string.midi_note, value.isEmpty() ? "60" : value);
                break;
            case "cc":
                fillMidi("cc:", R.string.midi_cc, value.isEmpty() ? "20" : value);
                break;
            case "daw":
                fillChoice("daw:", value, Daw.getNames(mProtocol.equals(Profile.HUI)));
                break;
            case "obs":
                fillChoice("obs:", value, Obs.getNames());
                break;
            default:
                final EditText text = createText(old, false);
                addRow(mAction, R.string.kind_other, text);
                final TextView help = new TextView(mActivity);
                help.setText(R.string.action_help);
                mAction.addView(help);
                mReader = () -> text.getText().toString().trim();
                break;
        }
    }

    private EditText createText(String value, boolean number) {
        final EditText text = new EditText(mActivity);
        text.setInputType(number ? InputType.TYPE_CLASS_NUMBER
                : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        text.setText(value);
        return text;
    }

    private void fillChoice(String prefix, String value, List<String> names) {
        final List<String> all = new ArrayList<>(names);
        if (!value.isEmpty() && !all.contains(value)) {
            all.add(value);
        }
        final Spinner spinner = createSpinner(all, all.indexOf(value));
        mAction.addView(spinner);
        mReader = () -> prefix + spinner.getSelectedItem();
    }

    private void fillKey(String value) {
        final LinearLayout row = new LinearLayout(mActivity);
        final CheckBox[] boxes = new CheckBox[Player.MODIFIERS.length];
        String rest = value;
        final List<String> on = new ArrayList<>();
        for (int plus = rest.indexOf('+'); plus > 0 && plus < rest.length() - 1; plus = rest.indexOf('+')) {
            on.add(rest.substring(0, plus));
            rest = rest.substring(plus + 1);
        }
        for (int i = 0; i < boxes.length; i++) {
            boxes[i] = new CheckBox(mActivity);
            boxes[i].setText(i == 0 ? mActivity.getString(R.string.mod) : Player.MODIFIERS[i]);
            boxes[i].setChecked(on.contains(Player.MODIFIERS[i]));
            row.addView(boxes[i]);
        }
        final List<String> names = new ArrayList<>();
        for (char c = 'A'; c <= 'Z'; c++) {
            names.add(String.valueOf(c));
        }
        for (char c : "0123456789-=[];'`\\,./".toCharArray()) {
            names.add(String.valueOf(c));
        }
        names.addAll(Player.getKeyNames());
        names.addAll(Arrays.asList(Player.MODIFIERS));
        if (!rest.isEmpty() && !names.contains(rest)) {
            names.add(rest);
        }
        final Spinner key = createSpinner(names, names.indexOf(rest));
        addRow(mAction, R.string.kind_key, key);
        mAction.addView(row);
        mReader = () -> {
            final StringBuilder action = new StringBuilder("key:");
            for (int i = 0; i < boxes.length; i++) {
                if (boxes[i].isChecked()) {
                    action.append(Player.MODIFIERS[i]).append('+');
                }
            }
            return action.append(key.getSelectedItem()).toString();
        };
    }

    private void fillMidi(String prefix, int title, String value) {
        final String[] part = value.split("/", 2);
        final EditText number = createText(part[0], false);
        addRow(mAction, title, number);
        final List<String> channels = new ArrayList<>();
        for (int i = 1; i <= 16; i++) {
            channels.add(String.valueOf(i));
        }
        final Spinner channel = createSpinner(channels, part.length > 1 ? channels.indexOf(part[1]) : 0);
        addRow(mAction, R.string.midi_channel, channel);
        mReader = () -> {
            final int place = channel.getSelectedItemPosition();
            return prefix + number.getText().toString().trim() + (place == 0 ? "" : "/" + (place + 1));
        };
    }
}
