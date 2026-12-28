// Copyright (C) 2026 The LineageOS Project
// SPDX-License-Identifier: Apache-2.0
//
// Cubase and Nuendo, 12 and newer, for the two profiles "Cubase / Nuendo" of USB tools. See README.md.
// The language is ECMAScript 5: that is what the MIDI Remote of Steinberg runs.

var midiremote = require('midiremote_api_v1')

var driver = midiremote.makeDeviceDriver('Lenovo', 'TB-X605F', 'LineageOS TB-X605F')
var input = driver.mPorts.makeMidiInput()
var output = driver.mPorts.makeMidiOutput()
driver.makeDetectionUnit().detectPortPair(input, output)
    .expectInputNameContains('TB-X605F').expectOutputNameContains('TB-X605F')

var surface = driver.mSurface
var page = driver.mMapping.makePage('Mixer')
var host = page.mHostAccess
var TRACKS = 8
var ON = 127

// What the tablet has to show. It is sent again when the tablet opens the profile
var messages = {}

function send(device, name, message) {
    messages[name] = message
    output.sendMidi(device, message)
}

function sendText(device, number, text) {
    var message = [0xf0, 0x7d, 0x58, 0x36, number]
    for (var i = 0; i < Math.min(text.length, 24); i++) {
        var code = text.charCodeAt(i)
        message.push(code >= 32 && code < 127 ? code : 63)
    }
    message.push(0xf7)
    send(device, 'text' + number, message)
}

input.mOnSysex = function (device, message) {
    if (message[1] === 0x7d && message[2] === 0x58 && message[3] === 0x36) {
        for (var name in messages) {
            output.sendMidi(device, messages[name])
        }
    }
}

// A button is a note of the channel 2, a fader or a knob is a controller of the channel 1

function makeButton(number, x, y) {
    var button = surface.makeButton(x, y, 2, 2)
    button.mSurfaceValue.mMidiBinding.setInputPort(input).bindToNote(1, number)
    button.mSurfaceValue.mOnProcessValueChange = function (device, value) {
        send(device, 'button' + number, [0x91, number, value > 0 ? ON : 0])
    }
    return button.mSurfaceValue
}

function bindControl(value, number, text, useValueTitle) {
    value.mMidiBinding.setInputPort(input).bindToControlChange(0, number)
    value.mOnProcessValueChange = function (device, position) {
        send(device, 'control' + number, [0xb0, number, Math.round(position * 127)])
    }
    if (text >= 0) {
        value.mOnTitleChange = function (device, objectTitle, valueTitle) {
            sendText(device, text, useValueTitle ? valueTitle : objectTitle)
        }
    }
    return value
}

function makeMeter(number, name) {
    var value = surface.makeCustomValueVariable(name)
    var last = -1
    value.mOnProcessValueChange = function (device, level) {
        var step = Math.round(level * 127)
        if (step !== last) {
            last = step
            output.sendMidi(device, [0xb0, number, step])
        }
    }
    return value
}

// The mixer: eight tracks and the main output

var bank = host.mMixConsole.makeMixerBankZone('Tracks').excludeInputChannels().excludeOutputChannels()

for (var i = 0; i < TRACKS; i++) {
    var channel = bank.makeMixerBankChannel()
    var x = i * 4
    page.makeValueBinding(bindControl(surface.makeKnob(x, 0, 4, 4).mSurfaceValue, 32 + i, -1), channel.mValue.mPan)
    page.makeValueBinding(makeButton(16 + i, x, 4), channel.mValue.mRecordEnable).setTypeToggle()
    page.makeValueBinding(makeButton(8 + i, x + 2, 4), channel.mValue.mSolo).setTypeToggle()
    page.makeValueBinding(makeButton(i, x, 6), channel.mValue.mMute).setTypeToggle()
    page.makeValueBinding(makeButton(24 + i, x + 2, 6), channel.mValue.mSelected).setTypeToggle()
    page.makeValueBinding(bindControl(surface.makeFader(x, 8, 4, 12).mSurfaceValue, 16 + i, i, false),
        channel.mValue.mVolume)
    page.makeValueBinding(makeMeter(48 + i, 'Meter ' + (i + 1)), channel.mValue.mVUMeter)
}

var main = host.mMixConsole.makeMixerBankZone('Main').includeOutputChannels().makeMixerBankChannel()
page.makeValueBinding(bindControl(surface.makeFader(32, 8, 4, 12).mSurfaceValue, 24, -1), main.mValue.mVolume)
page.makeValueBinding(makeMeter(56, 'Meter main'), main.mValue.mVUMeter)

// The eight focused quick controls: those of the track, of a plug-in or of an instrument

for (var j = 0; j < 8; j++) {
    page.makeValueBinding(bindControl(surface.makeKnob(j * 4, 21, 4, 4).mSurfaceValue, 40 + j, 24 + j, true),
        host.mFocusedQuickControls.getByIndex(j))
}

// The transport and the commands

var transport = host.mTransport.mValue
page.makeValueBinding(makeButton(64, 40, 0), transport.mStart).setTypeToggle()
page.makeValueBinding(makeButton(65, 42, 0), transport.mStop).setTypeToggle()
page.makeValueBinding(makeButton(66, 44, 0), transport.mRecord).setTypeToggle()
page.makeValueBinding(makeButton(67, 46, 0), transport.mCycleActive).setTypeToggle()
page.makeValueBinding(makeButton(68, 48, 0), transport.mMetronomeActive).setTypeToggle()
page.makeValueBinding(makeButton(79, 40, 2), transport.mRewind)
page.makeValueBinding(makeButton(80, 42, 2), transport.mForward)
page.makeActionBinding(makeButton(76, 44, 2), bank.mAction.mPrevBank)
page.makeActionBinding(makeButton(77, 46, 2), bank.mAction.mNextBank)

// The names of https://steinbergmedia.github.io/midiremote_api_doc/examples/commandbindings
var COMMANDS = [
    [69, 'Edit', 'Undo'],
    [70, 'Edit', 'Redo'],
    [71, 'File', 'Save'],
    [81, 'Quantize Category', 'Quantize'],
    [82, 'Marker', 'Add Position Marker on Active Track'],
    [83, 'Edit', 'Duplicate'],
    [84, 'Edit', 'Split at Cursor'],
    [85, 'Edit', 'Delete']
]
for (var k = 0; k < COMMANDS.length; k++) {
    page.makeCommandBinding(makeButton(COMMANDS[k][0], 40 + k % 4 * 2, 4 + Math.floor(k / 4) * 2),
        COMMANDS[k][1], COMMANDS[k][2])
}
