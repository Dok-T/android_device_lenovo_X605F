# name=TB-X605F
# supportedDevices=TB-X605F MIDI
#
# Copyright (C) 2026 The LineageOS Project
# SPDX-License-Identifier: Apache-2.0
#
# The step sequencer and the mixer of FL Studio on the tablet, for the two profiles "FL Studio" of USB tools.
# Copy the folder TB-X605F to Documents/Image-Line/FL Studio/Settings/Hardware, see README.md.

import channels
import device
import general
import midi
import mixer
import patterns
import transport

ROWS = 8
STEPS = 16
TRACKS = 8
# The velocity of a light is a color of the tablet
OFF, BLUE, GREEN, RED, YELLOW, ORANGE, PURPLE, TURQUOISE = range(8)
ON = 127
NOTE, CONTROL = 0x90, 0xB0
# Texts of the tablet
TEXT_CHANNELS, TEXT_TIME, TEXT_PATTERN = 16, 32, 33
PLAY, STOP, RECORD, LOOP, CLICK, UNDO, REDO, SAVE, PATTERN_DOWN, PATTERN_UP, ROWS_UP, ROWS_DOWN, BANK_LEFT, \
    BANK_RIGHT, TAP = range(64, 79)


class Tablet:

    def __init__(self):
        self.first_channel = 0
        self.first_track = 1
        self.sent = {}
        self.idle = 0

    # What the tablet shows: everything is compared with what it has, and only the changes go over the cable

    def send(self, kind, channel, number, value):
        key = (kind, channel, number)
        if self.sent.get(key) != value:
            self.sent[key] = value
            device.midiOutMsg(kind, channel, number, value)

    def text(self, number, text):
        key = ('text', number)
        if self.sent.get(key) != text:
            self.sent[key] = text
            letters = bytes(ord(c) if 32 <= ord(c) < 127 else 63 for c in text[:24])
            device.midiOutSysex(bytes([0xF0, 0x7D, 0x58, 0x36, number]) + letters + bytes([0xF7]))

    def show(self):
        self.show_steps()
        self.show_mixer()
        self.button(PLAY, transport.isPlaying())
        self.button(RECORD, transport.isRecording())
        self.button(LOOP, transport.getLoopMode())
        self.button(CLICK, general.getUseMetronome())
        self.text(TEXT_TIME, transport.getSongPosHint())
        self.text(TEXT_PATTERN, patterns.getPatternName(patterns.patternNumber()))

    def button(self, number, on):
        self.send(NOTE, 1, number, ON if on else 0)

    def show_steps(self):
        count = channels.channelCount()
        self.first_channel = max(0, min(self.first_channel, count - 1))
        playing = mixer.getSongStepPos() % STEPS if transport.isPlaying() else -1
        for row in range(ROWS):
            channel = self.first_channel + row
            there = channel < count
            self.text(TEXT_CHANNELS + row, channels.getChannelName(channel) if there else '')
            self.button(32 + row, there and channels.isChannelMuted(channel))
            self.send(CONTROL, 0, 40 + row, round(channels.getChannelVolume(channel) * 127) if there else 0)
            for step in range(STEPS):
                on = there and channels.getGridBit(channel, step)
                color = (ORANGE if on else TURQUOISE) if step == playing and there \
                    else OFF if not on else BLUE if step // 4 % 2 == 0 else PURPLE
                self.send(NOTE, 0, row * STEPS + step, color)

    def show_mixer(self):
        # The last track of FL Studio is "Current"
        count = mixer.trackCount() - 1
        self.first_track = max(1, min(self.first_track, count - TRACKS))
        for i in range(TRACKS):
            track = self.first_track + i
            self.text(i, mixer.getTrackName(track))
            self.button(i, mixer.isTrackMuted(track))
            self.button(8 + i, mixer.isTrackSolo(track))
            self.button(16 + i, mixer.isTrackArmed(track))
            self.button(24 + i, mixer.trackNumber() == track)
            self.send(CONTROL, 0, 16 + i, round(mixer.getTrackVolume(track) * 127))
            self.send(CONTROL, 0, 32 + i, round((mixer.getTrackPan(track) + 1) * 63.5))
        self.send(CONTROL, 0, 24, round(mixer.getTrackVolume(0) * 127))

    def meters(self):
        for i in range(TRACKS + 1):
            track = 0 if i == TRACKS else self.first_track + i
            peak = mixer.getTrackPeaks(track, midi.PEAK_LR)
            self.send(CONTROL, 0, 48 + i, round(max(0, min(1, peak)) * 127))

    # What the user does

    def on_steps(self, number):
        channel = self.first_channel + number // STEPS
        if channel < channels.channelCount():
            channels.setGridBit(channel, number % STEPS, not channels.getGridBit(channel, number % STEPS))

    def on_button(self, number):
        track = self.first_track + number % 8
        if number < 8:
            mixer.muteTrack(track)
        elif number < 16:
            mixer.soloTrack(track)
        elif number < 24:
            mixer.armTrack(track)
        elif number < 32:
            mixer.setTrackNumber(track)
        elif number < 40:
            channel = self.first_channel + number - 32
            if channel < channels.channelCount():
                channels.muteChannel(channel)
        elif number == PLAY:
            transport.start()
        elif number == STOP:
            transport.stop()
        elif number == RECORD:
            transport.record()
        elif number == LOOP:
            transport.setLoopMode()
        elif number == CLICK:
            transport.globalTransport(midi.FPT_Metronome, 1)
        elif number == UNDO:
            general.undoUp()
        elif number == REDO:
            general.undoDown()
        elif number == SAVE:
            transport.globalTransport(midi.FPT_Save, 1)
        elif number == TAP:
            transport.globalTransport(midi.FPT_TapTempo, 1)
        elif number in (PATTERN_DOWN, PATTERN_UP):
            pattern = patterns.patternNumber() + (1 if number == PATTERN_UP else -1)
            if 1 <= pattern <= patterns.patternMax():
                patterns.jumpToPattern(pattern)
        elif number in (ROWS_UP, ROWS_DOWN):
            first = self.first_channel + (ROWS if number == ROWS_DOWN else -ROWS)
            if first < channels.channelCount():
                self.first_channel = max(0, first)
        elif number in (BANK_LEFT, BANK_RIGHT):
            self.first_track += TRACKS if number == BANK_RIGHT else -TRACKS

    def on_control(self, number, value):
        # The fader is already there: no need to send it back
        self.sent[(CONTROL, 0, number)] = value
        track = self.first_track + number % 8
        if 16 <= number < 24:
            mixer.setTrackVolume(track, value / 127)
        elif number == 24:
            mixer.setTrackVolume(0, value / 127)
        elif 32 <= number < 40:
            # 64 is the middle
            mixer.setTrackPan(track, max(-1, (value - 64) / 63))
        elif 40 <= number < 48:
            channel = self.first_channel + number - 40
            if channel < channels.channelCount():
                channels.setChannelVolume(channel, value / 127)


tablet = Tablet()


def OnInit():
    tablet.sent.clear()
    tablet.show()


def OnRefresh(flags):
    tablet.show()


def OnDoFullRefresh():
    tablet.sent.clear()
    tablet.show()


def OnIdle():
    # Some changes have no event. This comes about fifty times a second
    tablet.idle = (tablet.idle + 1) % 5
    if tablet.idle == 0:
        tablet.show()


def OnUpdateBeatIndicator(value):
    tablet.show()


def OnUpdateMeters():
    tablet.meters()


def OnSysEx(event):
    # The tablet has just opened the profile and shows nothing yet
    if bytes(event.sysex)[1:4] == bytes([0x7D, 0x58, 0x36]):
        event.handled = True
        tablet.sent.clear()
        tablet.show()


def OnMidiMsg(event):
    kind = event.status & 0xF0
    channel = event.status & 0x0F
    if kind in (0x80, NOTE) and channel < 2:
        event.handled = True
        if kind == NOTE and event.data2 > 0:
            if channel == 0:
                tablet.on_steps(event.data1)
            else:
                tablet.on_button(event.data1)
            tablet.show()
    elif kind == CONTROL and channel == 0 and (16 <= event.data1 < 48):
        event.handled = True
        tablet.on_control(event.data1, event.data2)
