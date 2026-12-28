# Files for the PC

The USB tools of the tablet speak the own language of some programs. Three of them need a file on the PC, the others need nothing.
In the app, **Music and editing**: open a profile, then **Help** shows the same steps.

| Program | On the PC | Connection |
|---|---|---|
| Ableton Live | nothing: choose the control surface **APC mini** | USB |
| FL Studio | the folder `FL Studio/TB-X605F` | USB |
| Cubase, Nuendo 12 and newer | `Cubase/Lenovo_TB-X605F.js` | USB |
| REAPER, Ardour | nothing: turn on OSC | Wi-Fi |
| OBS Studio 28 and newer | nothing: turn on the WebSocket server | Wi-Fi |
| Mixxx 2.4 and newer | the two files of `Mixxx` | USB |
| Logic, Studio One, Premiere, Audition, DaVinci Resolve (Fairlight) | nothing: add a Mackie Control | USB |
| Pro Tools | nothing: add a HUI | USB |

## FL Studio

1. Copy the folder `TB-X605F` to `Documents/Image-Line/FL Studio/Settings/Hardware`.
2. Connect the tablet, open the profile "FL Studio: steps" or "FL Studio: mixer".
3. **Options > MIDI settings**. Input `TB-X605F MIDI`: turn on **Enable**, controller type **TB-X605F**, port 60.
   Output `TB-X605F MIDI`: port 60 too. Without the same port on both sides the tablet stays dark.

## Cubase and Nuendo

1. Copy `Lenovo_TB-X605F.js` to `Documents/Steinberg/Cubase/MIDI Remote/Driver Scripts/Local/Lenovo/TB-X605F` (create the two last
   folders; for Nuendo, `Nuendo` instead of `Cubase`). The names of the folders and of the file have to be these.
2. Connect the tablet, open one of the two profiles "Cubase".
3. In the tab **MIDI Remote** of the lower zone, **Reload Scripts**. The two profiles use the same script.

## Mixxx

1. Copy `TB-X605F.midi.xml` and `TB-X605F.js` to the folder `controllers` of the settings of Mixxx
   (Windows `%LOCALAPPDATA%\Mixxx\controllers`, Linux `~/.mixxx/controllers`).
2. **Preferences > Controllers > TB-X605F MIDI**: turn it on, load the mapping **TB-X605F**.

## What was tried

| | How |
|---|---|
| OBS 30.0.2, REAPER 7, Ardour 8.4 | with the real programs on Linux: buttons, lights, names, levels of the faders, time |
| FL Studio script | on a small imitation, every call checked against the [published stubs](https://pypi.org/project/fl-studio-api-stubs/) |
| Cubase script | on an imitation made from the [reference of Steinberg](https://steinbergmedia.github.io/midiremote_api_doc/) |
| Live (APC mini), Mixxx, Logic, Pro Tools and the others | with the messages only, **not with the program** |

Network: OBS asks for its password. OSC has none: use it only on a network that you trust.
