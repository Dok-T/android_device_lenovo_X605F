/*
 * Copyright (C) 2026 The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.x605f.usbtools;

import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * OBS Studio 28 and newer, with the WebSocket server that it brings (Tools > WebSocket Server Settings). The protocol:
 * https://github.com/obsproject/obs-websocket/blob/master/docs/generated/protocol.md
 *
 * {@code obs:scene1} shows a scene, {@code obs:source1} shows or hides a source of the scene, {@code obs:mute1} and
 * {@code obs:volume1} are for the sounds, in the order of OBS.
 */
final class Obs extends Network {

    static final int PORT = 4455;
    private static final String PREFIX = "obs:";
    private static final int CONNECT_MS = 5000;
    private static final int SILENCE_MS = 5000;
    private static final int MAX_FRAME = 4 << 20;
    private static final int WRONG_PASSWORD = 4009;
    /** General, scenes, inputs, outputs, items of a scene, windows, and the levels of the sounds. */
    private static final int EVENTS = 1 | 1 << 2 | 1 << 3 | 1 << 6 | 1 << 7 | 1 << 10 | 1 << 16;
    private static final int SCENES = 16;
    private static final int SOUNDS = 8;
    /** Name, request, event that says whether it is on. */
    private static final String[][] SWITCHES = {
            {"stream", "ToggleStream", "StreamStateChanged", "GetStreamStatus"},
            {"record", "ToggleRecord", "RecordStateChanged", "GetRecordStatus"},
            {"virtualcam", "ToggleVirtualCam", "VirtualcamStateChanged", "GetVirtualCamStatus"},
            {"replay", "ToggleReplayBuffer", "ReplayBufferStateChanged", "GetReplayBufferStatus"}};

    private final String mPassword;
    private final String mWrongPassword;
    private final SecureRandom mRandom = new SecureRandom();
    private final Object mWriteLock = new Object();
    private OutputStream mOut;

    private final List<String> mScenes = new ArrayList<>();
    private String mScene = "";
    private String mPreview = "";
    /** The sources of the scene: name, number and whether it is shown. */
    private final List<String> mSources = new ArrayList<>();
    private final List<Integer> mSourceIds = new ArrayList<>();
    private final List<Boolean> mSourceOn = new ArrayList<>();
    private String mSourceScene = "";
    private final List<String> mInputs = new ArrayList<>();
    private final List<String> mSounds = new ArrayList<>();
    private final Map<String, Boolean> mMuted = new HashMap<>();
    private final Map<String, Float> mVolumes = new HashMap<>();
    private final Map<String, Float> mLevels = new HashMap<>();
    private final Map<String, Boolean> mOn = new HashMap<>();
    private String mTime = "";
    private long mTimeAsked;

    Obs(String host, int port, String password, String wrongPassword, Runnable onChanged) {
        super(host, port, onChanged);
        mPassword = password;
        mWrongPassword = wrongPassword;
    }

    /** The names for the choices of the user. */
    static List<String> getNames() {
        final List<String> names = new ArrayList<>();
        for (int i = 1; i <= SCENES; i++) {
            names.add("scene" + i);
        }
        for (int i = 1; i <= SOUNDS; i++) {
            names.addAll(Arrays.asList("mute" + i, "volume" + i, "source" + i));
        }
        for (String[] item : SWITCHES) {
            names.add(item[0]);
        }
        names.addAll(Arrays.asList("pause", "save_replay", "studio", "transition", "time"));
        return names;
    }

    // What the controls ask

    @Override
    boolean knows(String action) {
        return action.startsWith(PREFIX) && action.indexOf('|') < 0;
    }

    /** From 0, for scene1 or volume12, or -1. */
    private static int getIndex(String name) {
        final String digits = name.replaceAll("\\D", "");
        return Player.parse(digits, 10, 0) - 1;
    }

    private static <T> T get(List<T> list, int index) {
        return index >= 0 && index < list.size() ? list.get(index) : null;
    }

    @Override
    void press(String action, boolean down) {
        if (!down || !isConnected()) {
            return;
        }
        final String name = Player.getValue(action);
        final int index = getIndex(name);
        for (String[] item : SWITCHES) {
            if (item[0].equals(name)) {
                request(item[1], null);
                return;
            }
        }
        if (name.startsWith("scene") && get(mScenes, index) != null) {
            // With two screens in OBS the scene is prepared first, and the button of the transition shows it
            request(isOn("studio") ? "SetCurrentPreviewScene" : "SetCurrentProgramScene",
                    json("sceneName", mScenes.get(index)));
        } else if (name.startsWith("source") && get(mSources, index) != null) {
            request("SetSceneItemEnabled", json("sceneName", mSourceScene, "sceneItemId", mSourceIds.get(index),
                    "sceneItemEnabled", !mSourceOn.get(index)));
        } else if (name.startsWith("mute") && get(mSounds, index) != null) {
            request("ToggleInputMute", json("inputName", mSounds.get(index)));
        } else if (name.equals("pause")) {
            request("ToggleRecordPause", null);
        } else if (name.equals("save_replay")) {
            request("SaveReplayBuffer", null);
        } else if (name.equals("transition")) {
            request("TriggerStudioModeTransition", null);
        } else if (name.equals("studio")) {
            request("SetStudioModeEnabled", json("studioModeEnabled", !isOn("studio")));
        }
    }

    private boolean isOn(String name) {
        return Boolean.TRUE.equals(mOn.get(name));
    }

    /** The fader follows the ear: the cube is near what a mixing console does. */
    @Override
    void move(String action, float value) {
        final String sound = getSound(action);
        if (sound != null && isConnected()) {
            mVolumes.put(sound, value);
            request("SetInputVolume", json("inputName", sound, "inputVolumeMul", (double) value * value * value));
        }
    }

    private String getSound(String action) {
        return action.startsWith(PREFIX + "volume") || action.startsWith(PREFIX + "mute")
                ? get(mSounds, getIndex(action)) : null;
    }

    @Override
    int getLight(String action) {
        final String name = Player.getValue(action);
        final int index = getIndex(name);
        if (name.startsWith("scene")) {
            final String scene = get(mScenes, index);
            // Red is on the air, green is prepared
            return scene == null ? OFF : scene.equals(mScene) ? 3 : isOn("studio") && scene.equals(mPreview) ? 2 : OFF;
        }
        if (name.startsWith("source")) {
            return Boolean.TRUE.equals(get(mSourceOn, index)) ? ON : OFF;
        }
        if (name.startsWith("mute")) {
            return Boolean.TRUE.equals(mMuted.get(getSound(action))) ? ON : OFF;
        }
        return isOn(name) ? name.equals("pause") ? ON | BLINK : ON : OFF;
    }

    @Override
    float getValue(String action) {
        final Float value = mVolumes.get(getSound(action));
        return value == null ? 0 : value;
    }

    @Override
    float getMeter(String action) {
        final Float level = mLevels.get(getSound(action));
        return level == null ? 0 : level;
    }

    @Override
    String getText(String action) {
        final String name = Player.getValue(action);
        final int index = getIndex(name);
        final String text;
        if (name.startsWith("scene")) {
            text = get(mScenes, index);
        } else if (name.startsWith("source")) {
            text = get(mSources, index);
        } else if (name.startsWith("mute") || name.startsWith("volume")) {
            text = getSound(action);
        } else if (name.equals("time")) {
            text = isConnected() ? mTime : getError();
        } else {
            return null;
        }
        return text == null ? "" : text;
    }

    // Messages of obs-websocket

    private static JSONObject json(Object... pairs) {
        final JSONObject object = new JSONObject();
        try {
            for (int i = 0; i < pairs.length; i += 2) {
                object.put((String) pairs[i], pairs[i + 1]);
            }
        } catch (JSONException e) {
            throw new IllegalArgumentException(e);
        }
        return object;
    }

    private void request(String type, JSONObject data) {
        // The id brings back the name with the answer, which does not have it
        final String id = data == null ? "" : data.optString("inputName");
        final JSONObject request = json("requestType", type, "requestId", id);
        send(6, data == null ? request : put(request, "requestData", data));
    }

    private static JSONObject put(JSONObject object, String name, Object value) {
        try {
            return object.put(name, value);
        } catch (JSONException e) {
            throw new IllegalArgumentException(e);
        }
    }

    private void send(int code, JSONObject data) {
        onSender(() -> writeFrame(1, json("op", code, "d", data).toString().getBytes(StandardCharsets.UTF_8)));
    }

    /** The answer to the challenge: the password never goes over the network. */
    static String getAnswer(String password, String salt, String challenge) {
        return hash(hash(password + salt) + challenge);
    }

    private static String hash(String text) {
        try {
            return Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(
                    text.getBytes(StandardCharsets.UTF_8)), Base64.NO_WRAP);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private void onText(String text) {
        try {
            final JSONObject message = new JSONObject(text);
            final JSONObject data = message.getJSONObject("d");
            switch (message.getInt("op")) {
                case 0:
                    final JSONObject identify = json("rpcVersion", 1, "eventSubscriptions", EVENTS);
                    final JSONObject challenge = data.optJSONObject("authentication");
                    if (challenge != null) {
                        identify.put("authentication", getAnswer(mPassword, challenge.getString("salt"),
                                challenge.getString("challenge")));
                    }
                    send(1, identify);
                    break;
                case 2:
                    setError(null);
                    setConnected(true);
                    refresh();
                    break;
                case 5:
                    onEvent(data.getString("eventType"), data.optJSONObject("eventData"));
                    break;
                case 7:
                    final JSONObject answer = data.optJSONObject("responseData");
                    if (answer != null && data.getJSONObject("requestStatus").getBoolean("result")) {
                        onAnswer(data.getString("requestType"), data.optString("requestId"), answer);
                    }
                    break;
                default:
                    break;
            }
        } catch (JSONException e) {
            // A message that a newer OBS changed: the others still work
        }
    }

    private void refresh() {
        mScenes.clear();
        mInputs.clear();
        mSounds.clear();
        mOn.clear();
        mTime = "";
        request("GetSceneList", null);
        request("GetInputList", null);
        request("GetStudioModeEnabled", null);
        for (String[] item : SWITCHES) {
            request(item[3], null);
        }
    }

    private void onAnswer(String type, String name, JSONObject answer) throws JSONException {
        switch (type) {
            case "GetSceneList":
                mScene = answer.optString("currentProgramSceneName");
                mPreview = answer.isNull("currentPreviewSceneName") ? "" : answer.optString("currentPreviewSceneName");
                setScenes(answer.getJSONArray("scenes"));
                askSources();
                break;
            case "GetSceneItemList":
                setSources(answer.getJSONArray("sceneItems"));
                break;
            case "GetInputList":
                final JSONArray inputs = answer.getJSONArray("inputs");
                mInputs.clear();
                for (int i = 0; i < inputs.length(); i++) {
                    mInputs.add(inputs.getJSONObject(i).getString("inputName"));
                }
                mSounds.retainAll(mInputs);
                for (String input : mInputs) {
                    // Only those with a sound have an answer
                    request("GetInputVolume", json("inputName", input));
                    request("GetInputMute", json("inputName", input));
                }
                break;
            case "GetInputVolume":
                mVolumes.put(name, (float) Math.cbrt(answer.getDouble("inputVolumeMul")));
                if (!mSounds.contains(name)) {
                    mSounds.add(name);
                    mSounds.sort((a, b) -> mInputs.indexOf(a) - mInputs.indexOf(b));
                }
                break;
            case "GetInputMute":
                mMuted.put(name, answer.getBoolean("inputMuted"));
                break;
            case "GetStudioModeEnabled":
                mOn.put("studio", answer.getBoolean("studioModeEnabled"));
                break;
            default:
                for (String[] item : SWITCHES) {
                    if (item[3].equals(type)) {
                        mOn.put(item[0], answer.getBoolean("outputActive"));
                    }
                }
                if (answer.has("outputPaused")) {
                    mOn.put("pause", answer.getBoolean("outputPaused"));
                }
                // The time of the recording, or else of the stream, without the thousandths
                if (answer.has("outputTimecode") && (type.equals("GetRecordStatus") || !isOn("record"))) {
                    final String time = answer.getString("outputTimecode");
                    mTime = answer.getBoolean("outputActive") ? time.substring(0, Math.min(8, time.length())) : "";
                }
                break;
        }
        changed();
    }

    /** OBS counts them from the bottom. */
    private void setScenes(JSONArray scenes) throws JSONException {
        mScenes.clear();
        for (int i = scenes.length() - 1; i >= 0; i--) {
            mScenes.add(scenes.getJSONObject(i).getString("sceneName"));
        }
    }

    private void askSources() {
        mSourceScene = isOn("studio") && !mPreview.isEmpty() ? mPreview : mScene;
        request("GetSceneItemList", json("sceneName", mSourceScene));
    }

    private void setSources(JSONArray items) throws JSONException {
        mSources.clear();
        mSourceIds.clear();
        mSourceOn.clear();
        for (int i = items.length() - 1; i >= 0; i--) {
            final JSONObject item = items.getJSONObject(i);
            mSources.add(item.getString("sourceName"));
            mSourceIds.add(item.getInt("sceneItemId"));
            mSourceOn.add(item.getBoolean("sceneItemEnabled"));
        }
    }

    private void onEvent(String type, JSONObject data) throws JSONException {
        if (data == null) {
            return;
        }
        for (String[] item : SWITCHES) {
            if (item[2].equals(type)) {
                mOn.put(item[0], data.getBoolean("outputActive"));
                if (item[0].equals("record")) {
                    mOn.put("pause", data.optString("outputState").endsWith("_PAUSED"));
                }
                request(item[3], null);
            }
        }
        switch (type) {
            case "CurrentProgramSceneChanged":
                mScene = data.getString("sceneName");
                askSources();
                break;
            case "CurrentPreviewSceneChanged":
                mPreview = data.getString("sceneName");
                askSources();
                break;
            case "SceneListChanged":
                setScenes(data.getJSONArray("scenes"));
                break;
            case "SceneCreated":
            case "SceneRemoved":
            case "SceneNameChanged":
                request("GetSceneList", null);
                break;
            case "StudioModeStateChanged":
                mOn.put("studio", data.getBoolean("studioModeEnabled"));
                request("GetSceneList", null);
                break;
            case "SceneItemEnableStateChanged":
            case "SceneItemCreated":
            case "SceneItemRemoved":
            case "SceneItemListReindexed":
                askSources();
                break;
            case "InputCreated":
            case "InputRemoved":
            case "InputNameChanged":
                request("GetInputList", null);
                break;
            case "InputMuteStateChanged":
                mMuted.put(data.getString("inputName"), data.getBoolean("inputMuted"));
                break;
            case "InputVolumeChanged":
                mVolumes.put(data.getString("inputName"), (float) Math.cbrt(data.getDouble("inputVolumeMul")));
                break;
            case "InputVolumeMeters":
                onLevels(data.getJSONArray("inputs"));
                break;
            default:
                break;
        }
        changed();
    }

    /** Twenty times a second. */
    private void onLevels(JSONArray inputs) throws JSONException {
        for (int i = 0; i < inputs.length(); i++) {
            final JSONObject input = inputs.getJSONObject(i);
            final JSONArray channels = input.getJSONArray("inputLevelsMul");
            double peak = 0;
            for (int j = 0; j < channels.length(); j++) {
                peak = Math.max(peak, channels.getJSONArray(j).getDouble(1));
            }
            // From -60 dB to 0
            mLevels.put(input.getString("inputName"),
                    (float) Math.max(0, Math.min(1, 1 + 20 * Math.log10(Math.max(peak, 1e-6)) / 60)));
        }
        final long now = System.nanoTime() / 1000000;
        if ((isOn("record") || isOn("stream")) && now - mTimeAsked >= 1000) {
            mTimeAsked = now;
            request(isOn("record") ? "GetRecordStatus" : "GetStreamStatus", null);
        }
    }

    // WebSocket, RFC 6455: only what a client needs

    @Override
    void read() throws IOException {
        try (Socket socket = new Socket()) {
            setLink(socket);
            socket.connect(new InetSocketAddress(mHost, mPort), CONNECT_MS);
            socket.setTcpNoDelay(true);
            socket.setSoTimeout(SILENCE_MS);
            final byte[] key = new byte[16];
            mRandom.nextBytes(key);
            final OutputStream out = socket.getOutputStream();
            out.write(("GET / HTTP/1.1\r\nHost: " + mHost + ":" + mPort + "\r\nUpgrade: websocket\r\n"
                    + "Connection: Upgrade\r\nSec-WebSocket-Key: " + Base64.encodeToString(key, Base64.NO_WRAP)
                    + "\r\nSec-WebSocket-Version: 13\r\nSec-WebSocket-Protocol: obswebsocket.json\r\n\r\n")
                    .getBytes(StandardCharsets.US_ASCII));
            final DataInputStream in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
            if (!readLine(in).contains(" 101 ")) {
                throw new IOException("not a WebSocket");
            }
            while (!readLine(in).isEmpty()) {
                continue;
            }
            synchronized (mWriteLock) {
                mOut = out;
            }
            readFrames(in);
        } finally {
            synchronized (mWriteLock) {
                mOut = null;
            }
        }
    }

    private static String readLine(DataInputStream in) throws IOException {
        final StringBuilder line = new StringBuilder();
        for (int value = in.readUnsignedByte(); value != '\n'; value = in.readUnsignedByte()) {
            if (line.length() > 8192) {
                throw new IOException("not HTTP");
            }
            if (value != '\r') {
                line.append((char) value);
            }
        }
        return line.toString();
    }

    private void readFrames(DataInputStream in) throws IOException {
        final ByteArrayOutputStream text = new ByteArrayOutputStream();
        boolean asked = false;
        while (true) {
            final int head;
            try {
                head = in.readUnsignedByte();
            } catch (SocketTimeoutException e) {
                // A PC that sleeps or a lost Wi-Fi does not end the link: only a ping without answer tells it
                if (asked) {
                    throw e;
                }
                asked = true;
                onSender(() -> writeFrame(9, new byte[0]));
                continue;
            }
            asked = false;
            final int second = in.readUnsignedByte();
            long size = second & 0x7f;
            if (size == 126) {
                size = in.readUnsignedShort();
            } else if (size == 127) {
                size = in.readLong();
            }
            if (size < 0 || size + text.size() > MAX_FRAME || (second & 0x80) != 0) {
                throw new IOException("bad frame");
            }
            final byte[] data = new byte[(int) size];
            in.readFully(data);
            switch (head & 0x0f) {
                case 0:
                case 1:
                    text.write(data);
                    if ((head & 0x80) != 0) {
                        final String message = new String(text.toByteArray(), StandardCharsets.UTF_8);
                        text.reset();
                        onMain(() -> onText(message));
                    }
                    break;
                case 8:
                    if (data.length >= 2 && ((data[0] & 0xff) << 8 | data[1] & 0xff) == WRONG_PASSWORD) {
                        onMain(() -> setError(mWrongPassword));
                    }
                    return;
                case 9:
                    writeFrame(10, data);
                    break;
                default:
                    break;
            }
        }
    }

    private void writeFrame(int code, byte[] data) throws IOException {
        final ByteArrayOutputStream frame = new ByteArrayOutputStream(data.length + 14);
        frame.write(0x80 | code);
        if (data.length < 126) {
            frame.write(0x80 | data.length);
        } else if (data.length < 0x10000) {
            frame.write(0x80 | 126);
            frame.write(data.length >> 8);
            frame.write(data.length);
        } else {
            frame.write(0x80 | 127);
            for (int i = 7; i >= 0; i--) {
                frame.write((int) ((long) data.length >> 8 * i));
            }
        }
        final byte[] mask = new byte[4];
        mRandom.nextBytes(mask);
        frame.write(mask);
        for (int i = 0; i < data.length; i++) {
            frame.write(data[i] ^ mask[i & 3]);
        }
        synchronized (mWriteLock) {
            if (mOut != null) {
                mOut.write(frame.toByteArray());
            }
        }
    }
}
