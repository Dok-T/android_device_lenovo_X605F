/*
 * Turns the USB port of the tablet into a keyboard and a mouse, a game controller, a MIDI controller, a drive or
 * webcams with sound for a PC. Several of them at once if the app asks for it, and a network for a second screen.
 *
 * The X605FUsbTools app connects to the socket and asks for one of them. The daemon then unbinds the
 * USB gadget of Android, binds its own, and gives the port back to Android when the app disconnects.
 *
 * Every message is one byte for the type, the size of the data in 4 bytes (big endian), then the data.
 *
 * From the app:
 *   H                  start the keyboard, the mouse and the touchpad
 *   B                  start the graphics tablet and the keyboard
 *   K 8 bytes          state of the keyboard, as in the boot protocol of USB HID
 *   M 5 bytes          buttons, x, y, wheel and sideways wheel of the mouse
 *   P 28 bytes         fingers on the touchpad, only after T 1: struct touch without its number
 *   G 7 bytes          the pen of a graphics tablet: struct pen without its number
 *   Z 7 bytes          the mouse of a graphics tablet: struct place without its number
 *   D 2 bytes + file   start the drive: 1 for a CD drive, 1 to let the PC write. The file comes with SCM_RIGHTS
 *   V 1 byte           start 1: the two webcams, 2: the microphone and the speakers, 3: both. 4 more for one webcam only
 *   F number, jpeg     one picture of the webcam 0 (front) or 1 (back)
 *   A sound            what the microphone hears: 48 kHz, 16 bits, one channel
 *   C 2 bytes          press a media key: its number in the consumer page of HID, low byte first. Only with the sound
 *   J 2 bytes          start a game controller: 1 for a gamepad or 7 for a guitar, 1 to be one for Xbox
 *   X 12 bytes         state of the controller: struct xbox without its two first bytes and its end
 *   Y                  start the MIDI controller, the keyboard and the mouse
 *   I bytes            MIDI
 *   W                  start the network, for a program that shows the screen of the PC
 *   N 1 byte (+ file)  what to have beside the next start: the bits of V, 8 a drive, 16 a CD drive, 32 the PC can write,
 *                      64 the network, 128 leave ADB alone. The file is the one of the drive. For one start only
 * To the app:
 *   O 4 bytes          started, with this number of webcams, 1 when there is a microphone and speakers, 1 when there is a
 *                      drive, 1 when there is the network. What the USB controller has no room for is not there
 *   E text             it did not start
 *   S 1 byte           1 when the PC uses the tablet, 0 when it does not
 *   L 1 byte           lights of the keyboard: 1 num lock, 2 caps lock, 4 scroll lock
 *   T 1 byte           1 when the PC reads the fingers itself, 0 when it only knows a mouse
 *   R 7 bytes          the PC opens a webcam: number, width, height, pictures per second. 0 for the last six when it closes it
 *   Q 1 byte           1: the PC listens to the microphone, 2: it plays something, 3: both
 *   A sound            what the PC plays: 48 kHz, 16 bits, two channels
 *   X 1 byte           1 when the controller is one for Xbox, 0 when it is a common one
 *   U 2 bytes          the game wants the controller to shake: heavy motor, light motor
 *   I bytes            MIDI
 *   N 4 bytes          the address of the PC on the network, when it asked for one
 */

#define _GNU_SOURCE
#include <dirent.h>
#include <errno.h>
#include <fcntl.h>
#include <limits.h>
#include <net/if.h>
#include <netinet/in.h>
#include <poll.h>
#include <pthread.h>
#include <signal.h>
#include <stdarg.h>
#include <stddef.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/mman.h>
#include <sys/socket.h>
#include <sys/stat.h>
#include <sys/un.h>
#include <time.h>
#include <unistd.h>

#include <linux/netlink.h>
#include <linux/rtnetlink.h>
#include <linux/usb/ch9.h>
#include <linux/usb/functionfs.h>
#include <linux/videodev2.h>
#include <tinyalsa/asoundlib.h>

#ifdef __ANDROID__
#include <cutils/properties.h>
#include <cutils/sockets.h>
#include <log/log.h>
#define LOG(...) ALOG(LOG_INFO, "x605f_usbd", __VA_ARGS__)
#else
#define LOG(...) do { fprintf(stderr, "x605f_usbd: " __VA_ARGS__); fputc('\n', stderr); } while (0)
#define property_set(name, value) LOG("%s=%s", name, value)
#define property_get_int32(name, value) (value)
#define property_get(name, value, other) ((void)(name), strcpy(value, other))
#define PROPERTY_VALUE_MAX 92
#endif

#define GADGETS "/config/usb_gadget"
#define NAME "x605f"
#define G GADGETS "/" NAME
/* The touchpad needs answers that the HID function of the kernel cannot give: it is a FunctionFS. init makes and
 * mounts it once (x605f_usbd.rc), because SELinux lets no other program mount a file system. */
#define TOUCHPAD G "/functions/ffs.x605f"
#define TOUCHPAD_FILES "/dev/x605f_touchpad"
#define XBOX G "/functions/ffs.x605f_pad"           /* the same for a controller for Xbox */
#define XBOX_FILES "/dev/x605f_gamepad"
#define NETWORK G "/functions/rndis.usb0"
#define CAMERAS 2
#define RATE 48000
#define MAX_FRAME (1024 * 1024)
#define ARRAY_SIZE(a) (sizeof(a) / sizeof((a)[0]))

#define VIDEO_CLASS "/sys/class/video4linux"

/* Not in the kernel headers of Android 9 and 10 */
#define UVC_EVENT_CONNECT (V4L2_EVENT_PRIVATE_START + 0)
#define UVC_EVENT_DISCONNECT (V4L2_EVENT_PRIVATE_START + 1)
#define UVC_EVENT_STREAMON (V4L2_EVENT_PRIVATE_START + 2)
#define UVC_EVENT_STREAMOFF (V4L2_EVENT_PRIVATE_START + 3)
#define UVC_EVENT_SETUP (V4L2_EVENT_PRIVATE_START + 4)
#define UVC_EVENT_DATA (V4L2_EVENT_PRIVATE_START + 5)
struct uvc_request_data {
    int32_t length;
    uint8_t data[60];
};
#define UVCIOC_SEND_RESPONSE _IOW('U', 1, struct uvc_request_data)

/* The probe and commit controls of USB Video Class 1.0 */
struct __attribute__((packed)) uvc_control {
    uint16_t hint;
    uint8_t format;
    uint8_t frame;
    uint32_t interval;
    uint16_t key_frame_rate;
    uint16_t p_frame_rate;
    uint16_t comp_quality;
    uint16_t comp_window;
    uint16_t delay;
    uint32_t max_frame_size;
    uint32_t max_payload;
};

static const uint8_t keyboard_desc[] = {
    0x05, 0x01, 0x09, 0x06, 0xa1, 0x01,             /* keyboard */
    0x05, 0x07, 0x19, 0xe0, 0x29, 0xe7, 0x15, 0x00, /* 8 modifier keys */
    0x25, 0x01, 0x75, 0x01, 0x95, 0x08, 0x81, 0x02,
    0x95, 0x01, 0x75, 0x08, 0x81, 0x01,             /* 1 reserved byte */
    0x95, 0x05, 0x75, 0x01, 0x05, 0x08, 0x19, 0x01, /* 5 lights */
    0x29, 0x05, 0x91, 0x02, 0x95, 0x01, 0x75, 0x03, 0x91, 0x01,
    0x95, 0x06, 0x75, 0x08, 0x15, 0x00, 0x26, 0xff, /* 6 keys */
    0x00, 0x05, 0x07, 0x19, 0x00, 0x2a, 0xff, 0x00, 0x81, 0x00, 0xc0,
};

static const uint8_t mouse_desc[] = {
    0x05, 0x01, 0x09, 0x02, 0xa1, 0x01, 0x09, 0x01, 0xa1, 0x00, /* mouse */
    0x05, 0x09, 0x19, 0x01, 0x29, 0x05, 0x15, 0x00, 0x25, 0x01, /* 5 buttons */
    0x95, 0x05, 0x75, 0x01, 0x81, 0x02, 0x95, 0x01, 0x75, 0x03, 0x81, 0x01,
    0x05, 0x01, 0x09, 0x30, 0x09, 0x31, 0x09, 0x38,             /* x, y and wheel */
    0x15, 0x81, 0x25, 0x7f, 0x75, 0x08, 0x95, 0x03, 0x81, 0x06,
    0x05, 0x0c, 0x0a, 0x38, 0x02, 0x95, 0x01, 0x81, 0x06,       /* sideways wheel */
    0xc0, 0xc0,
};

/* A gamepad with the numbers that Android wants: source.android.com/docs/compatibility/10/android-10-cdd#7_2_6_1
 * Linux, macOS and Steam know them too */
struct __attribute__((packed)) gamepad {
    uint16_t buttons;                               /* A B - X Y - LB RB - - back start guide L3 R3 - */
    uint8_t hat;                                    /* 0 up, then clockwise to 7. 8: nothing */
    int16_t x, y, z, rz;
    uint8_t gas, brake;
};

static const uint8_t gamepad_desc[] = {
    0x05, 0x01, 0x09, 0x05, 0xa1, 0x01,
    0x05, 0x09, 0x19, 0x01, 0x29, 0x10, 0x15, 0x00, 0x25, 0x01, 0x75, 0x01, 0x95, 0x10, 0x81, 0x02,
    0x05, 0x01, 0x09, 0x39, 0x25, 0x07, 0x35, 0x00, 0x46, 0x3b, 0x01, 0x65, 0x14, /* hat, in degrees */
    0x75, 0x04, 0x95, 0x01, 0x81, 0x42, 0x65, 0x00, 0x45, 0x00, 0x81, 0x03,
    0x09, 0x30, 0x09, 0x31, 0x09, 0x32, 0x09, 0x35, 0x16, 0x01, 0x80, 0x26, 0xff, 0x7f, /* two sticks */
    0x75, 0x10, 0x95, 0x04, 0x81, 0x02,
    0x05, 0x02, 0x09, 0xc4, 0x09, 0xc5, 0x15, 0x00, 0x26, 0xff, 0x00, 0x75, 0x08, 0x95, 0x02, 0x81, 0x02,
    0xc0,
};

/* What a wired controller for Xbox 360 says. Its bits and its axes are in drivers/input/joystick/xpad.c */
struct __attribute__((packed)) xbox {
    uint8_t type, size;
    uint8_t buttons[2];                             /* up down left right start back L3 R3, LB RB guide - A B X Y */
    uint8_t lt, rt;
    int16_t lx, ly, rx, ry;                         /* up is positive */
    uint8_t end[6];
};

enum { TOUCH = 1, ABILITIES, CERTIFICATE, INPUT_MODE, SWITCHES, POINTER, PEN };  /* numbers of the reports */

/* The pen of a graphics tablet, "External pen device" for Windows. The PC spreads the tablet over its screen */
struct __attribute__((packed)) pen {
    uint8_t number;
    uint8_t state;                                  /* 1: draws, 2: button, 4: rubber, 8: rubs out, 16: is near */
    uint16_t x, y, pressure;                        /* 0 to 32767, pressure 0 to 1023 */
};

/* The mouse next to it. It goes to a place, as the pen does */
struct __attribute__((packed)) place {
    uint8_t number;
    uint8_t buttons;                                /* 1: left, 2: right */
    uint16_t x, y;                                  /* 0 to 32767 */
    int8_t wheel, sideways;
};

static const uint8_t pen_desc[] = {
    0x05, 0x0d, 0x09, 0x01, 0xa1, 0x01, 0x85, PEN, 0x09, 0x20, 0xa1, 0x00, /* a stylus, which has: */
    0x09, 0x42, 0x09, 0x44, 0x09, 0x3c, 0x09, 0x45, 0x09, 0x32, /* the five states above */
    0x15, 0x00, 0x25, 0x01, 0x75, 0x01, 0x95, 0x05, 0x81, 0x02, 0x95, 0x03, 0x81, 0x03,
    0x05, 0x01, 0x26, 0xff, 0x7f, 0x75, 0x10, 0x95, 0x01,       /* x and y, on 217 x 136 mm */
    0x55, 0x0f, 0x65, 0x11, 0x35, 0x00,
    0x46, 0xd9, 0x00, 0x09, 0x30, 0x81, 0x02, 0x46, 0x88, 0x00, 0x09, 0x31, 0x81, 0x02,
    0x45, 0x00, 0x65, 0x00, 0x55, 0x00,
    0x05, 0x0d, 0x09, 0x30, 0x26, 0xff, 0x03, 0x81, 0x02,       /* pressure */
    0xc0, 0xc0,
    /* A mouse for the games. When a pen touches, Windows first waits to know if it holds or moves.
     * Microsoft advises a mouse next to a pen, and Linux before 6.4 ignores a pen that comes alone */
    0x05, 0x01, 0x09, 0x02, 0xa1, 0x01, 0x85, POINTER, 0x09, 0x01, 0xa1, 0x00,
    0x05, 0x09, 0x19, 0x01, 0x29, 0x02, 0x25, 0x01, 0x75, 0x01, 0x95, 0x02, 0x81, 0x02, /* two buttons */
    0x95, 0x06, 0x81, 0x03,
    0x05, 0x01, 0x09, 0x30, 0x09, 0x31, 0x26, 0xff, 0x7f, 0x75, 0x10, 0x95, 0x02, 0x81, 0x02, /* x and y */
    0x09, 0x38, 0x15, 0x81, 0x25, 0x7f, 0x75, 0x08, 0x95, 0x01, 0x81, 0x06,             /* wheel */
    0x05, 0x0c, 0x0a, 0x38, 0x02, 0x95, 0x01, 0x81, 0x06,                               /* sideways wheel */
    0xc0, 0xc0,
};

/*
 * A Windows Precision Touchpad, after the sample of Microsoft:
 * learn.microsoft.com/windows-hardware/design/component-guidelines/touchpad-sample-report-descriptors
 * Linux knows it too (hid-multitouch). The PC does the taps, the scrolling and the gestures itself.
 */
#define FINGERS 5
struct __attribute__((packed)) touch {
    uint8_t number;
    struct __attribute__((packed)) {
        uint8_t state;                              /* 1: a real finger, 2: on the glass, 4 high bits: which one */
        uint16_t x, y;
    } fingers[FINGERS];
    uint16_t time;                                  /* in units of 100 us */
    uint8_t count;
};

#define FINGER \
    0x09, 0x22, 0xa1, 0x02,                         /* finger: */ \
    0x15, 0x00, 0x25, 0x01, 0x09, 0x47, 0x09, 0x42, /* confidence, on the glass */ \
    0x95, 0x02, 0x75, 0x01, 0x81, 0x02, 0x81, 0x03, \
    0x25, 0x0f, 0x75, 0x04, 0x95, 0x01, 0x09, 0x51, 0x81, 0x02, /* which one */ \
    0x05, 0x01, 0x75, 0x10, 0x55, 0x0e, 0x65, 0x13, /* x and y: 500 points per inch, 8.66 x 8.66 inches */ \
    0x26, 0xea, 0x10, 0x35, 0x00, 0x46, 0x62, 0x03, \
    0x09, 0x30, 0x81, 0x02, 0x09, 0x31, 0x81, 0x02, \
    0x45, 0x00, 0x65, 0x00, 0x55, 0x00, 0x05, 0x0d, 0xc0

static const uint8_t touchpad_desc[] = {
    0x05, 0x0d, 0x09, 0x05, 0xa1, 0x01, 0x85, TOUCH,            /* touchpad */
    FINGER, FINGER, FINGER, FINGER, FINGER,
    0x55, 0x0c, 0x66, 0x01, 0x10, 0x47, 0xff, 0xff, 0x00, 0x00, /* time */
    0x27, 0xff, 0xff, 0x00, 0x00, 0x75, 0x10, 0x95, 0x01, 0x09, 0x56, 0x81, 0x02,
    0x45, 0x00, 0x65, 0x00, 0x55, 0x00,
    0x09, 0x54, 0x25, 0x7f, 0x75, 0x08, 0x81, 0x02,             /* count of fingers */
    /* No button here, the mouse has them: with one, Linux waits for clicks and leaves the taps off */
    0x85, ABILITIES, 0x09, 0x55, 0x09, 0x59,        /* most fingers, kind of buttons */
    0x25, 0x0f, 0x75, 0x04, 0x95, 0x02, 0xb1, 0x02,
    0x06, 0x00, 0xff, 0x85, CERTIFICATE, 0x09, 0xc5,            /* 256 bytes of Microsoft */
    0x26, 0xff, 0x00, 0x75, 0x08, 0x96, 0x00, 0x01, 0xb1, 0x02,
    0xc0,
    0x05, 0x0d, 0x09, 0x0e, 0xa1, 0x01, 0x85, INPUT_MODE,       /* what the PC wants: 0 mouse, 3 touchpad */
    0x09, 0x22, 0xa1, 0x02, 0x09, 0x52, 0x25, 0x0a, 0x75, 0x08, 0x95, 0x01, 0xb1, 0x02, 0xc0,
    0x09, 0x22, 0xa1, 0x00, 0x85, SWITCHES, 0x09, 0x57, 0x09, 0x58, /* fingers and buttons: on or off */
    0x25, 0x01, 0x75, 0x01, 0x95, 0x02, 0xb1, 0x02, 0x95, 0x06, 0xb1, 0x03, 0xc0,
    0xc0,
    /* Microsoft wants a mouse next to the touchpad. The one that moves is mouse_desc, which a BIOS knows */
    0x05, 0x01, 0x09, 0x02, 0xa1, 0x01, 0x85, POINTER, 0x09, 0x01, 0xa1, 0x00,
    0x05, 0x09, 0x19, 0x01, 0x29, 0x02, 0x25, 0x01, 0x75, 0x01, 0x95, 0x02, 0x81, 0x02,
    0x95, 0x06, 0x81, 0x03,
    0x05, 0x01, 0x09, 0x30, 0x09, 0x31, 0x15, 0x81, 0x25, 0x7f, 0x75, 0x08, 0x95, 0x02, 0x81, 0x06,
    0xc0, 0xc0,
};

/* The sample that Microsoft gives for a touchpad without a certificate. Windows 10 and later take it */
static const uint8_t certificate[256] = {
    0xfc, 0x28, 0xfe, 0x84, 0x40, 0xcb, 0x9a, 0x87, 0x0d, 0xbe, 0x57, 0x3c, 0xb6, 0x70, 0x09, 0x88,
    0x07, 0x97, 0x2d, 0x2b, 0xe3, 0x38, 0x34, 0xb6, 0x6c, 0xed, 0xb0, 0xf7, 0xe5, 0x9c, 0xf6, 0xc2,
    0x2e, 0x84, 0x1b, 0xe8, 0xb4, 0x51, 0x78, 0x43, 0x1f, 0x28, 0x4b, 0x7c, 0x2d, 0x53, 0xaf, 0xfc,
    0x47, 0x70, 0x1b, 0x59, 0x6f, 0x74, 0x43, 0xc4, 0xf3, 0x47, 0x18, 0x53, 0x1a, 0xa2, 0xa1, 0x71,
    0xc7, 0x95, 0x0e, 0x31, 0x55, 0x21, 0xd3, 0xb5, 0x1e, 0xe9, 0x0c, 0xba, 0xec, 0xb8, 0x89, 0x19,
    0x3e, 0xb3, 0xaf, 0x75, 0x81, 0x9d, 0x53, 0xb9, 0x41, 0x57, 0xf4, 0x6d, 0x39, 0x25, 0x29, 0x7c,
    0x87, 0xd9, 0xb4, 0x98, 0x45, 0x7d, 0xa7, 0x26, 0x9c, 0x65, 0x3b, 0x85, 0x68, 0x89, 0xd7, 0x3b,
    0xbd, 0xff, 0x14, 0x67, 0xf2, 0x2b, 0xf0, 0x2a, 0x41, 0x54, 0xf0, 0xfd, 0x2c, 0x66, 0x7c, 0xf8,
    0xc0, 0x8f, 0x33, 0x13, 0x03, 0xf1, 0xd3, 0xc1, 0x0b, 0x89, 0xd9, 0x1b, 0x62, 0xcd, 0x51, 0xb7,
    0x80, 0xb8, 0xaf, 0x3a, 0x10, 0xc1, 0x8a, 0x5b, 0xe8, 0x8a, 0x56, 0xf0, 0x8c, 0xaa, 0xfa, 0x35,
    0xe9, 0x42, 0xc4, 0xd8, 0x55, 0xc3, 0x38, 0xcc, 0x2b, 0x53, 0x5c, 0x69, 0x52, 0xd5, 0xc8, 0x73,
    0x02, 0x38, 0x7c, 0x73, 0xb6, 0x41, 0xe7, 0xff, 0x05, 0xd8, 0x2b, 0x79, 0x9a, 0xe2, 0x34, 0x60,
    0x8f, 0xa3, 0x32, 0x1f, 0x09, 0x78, 0x62, 0xbc, 0x80, 0xe3, 0x0f, 0xbd, 0x65, 0x20, 0x08, 0x13,
    0xc1, 0xe2, 0xee, 0x53, 0x2d, 0x86, 0x7e, 0xa7, 0x5a, 0xc5, 0xd3, 0x7d, 0x98, 0xbe, 0x31, 0x48,
    0x1f, 0xfb, 0xda, 0xaf, 0xa2, 0xa8, 0x6a, 0x89, 0xd6, 0xbf, 0xf2, 0xd3, 0x32, 0x2a, 0x9a, 0xe4,
    0xcf, 0x17, 0xb7, 0xb8, 0xf4, 0xe1, 0x33, 0x08, 0x24, 0x8b, 0xc4, 0x43, 0xa5, 0xe5, 0x24, 0xc2,
};

/* The report descriptor that follows, for the HID class */
/* The media keys of a common keyboard: one at a time, by its number in the consumer page of the HID usage tables */
static const uint8_t media_desc[] = {
    0x05, 0x0c, 0x09, 0x01, 0xa1, 0x01, 0x15, 0x00, 0x26, 0xff, 0x03,
    0x19, 0x00, 0x2a, 0xff, 0x03, 0x75, 0x10, 0x95, 0x01, 0x81, 0x00, 0xc0,
};

#define HID_DESC 9, 0x21, 0x11, 0x01, 0, 1, 0x22, sizeof(touchpad_desc) & 0xff, sizeof(touchpad_desc) >> 8

static const struct { uint16_t width, height; uint32_t max_size; } sizes[] = {
    { 1280, 720, 1280 * 720 }, { 640, 480, 640 * 480 },
};
/* 30, 20 and 10 pictures per second, in units of 100 ns */
static const uint32_t intervals[] = { 333333, 500000, 1000000 };

static int client = -1;
static int keyboard = -1, mouse = -1, pen = -1, gamepad = -1, midi = -1, media = -1;
static struct place last_place;                     /* what the PC knows of the mouse of the graphics tablet */
static int touchpad = -1, xbox = -1;                /* the control files of the FunctionFS */
static uint8_t input_mode, switches;
/* Reports that wait for the PC. A thread writes them, since FunctionFS has no write without wait */
struct writer {
    pthread_t thread;
    pthread_mutex_t lock;
    pthread_cond_t wake;
    uint8_t queue[16][32];
    size_t size;
    int (*same)(const void *, const void *);        /* 1 when a report can take the place of the one before */
    unsigned count;
    int file, stop;
};
#define WRITER { .lock = PTHREAD_MUTEX_INITIALIZER, .wake = PTHREAD_COND_INITIALIZER, .file = -1 }
static struct writer fingers = WRITER, buttons = WRITER;
static struct xbox pad;
static struct { pthread_t thread; int file; volatile int stop; } shake = { .file = -1 };
static char udc[128], android_gadget[64];
static int running, port_taken;                     /* 1: the PC sees one of our modes, Android had the port */
static int adb_waits;                               /* 1 when init stopped ADB for us */
static int64_t bind_again;                          /* when to look if Android has its port */
/* What the app wants beside the next mode: the bits of the message N */
enum { WEBCAMS = 1, SOUND = 2, ONE_WEBCAM = 4, DRIVE = 8, CD = 16, WRITABLE = 32, SCREEN = 64, KEEP_ADB = 128 };
static int beside, beside_file = -1, has_drive;
static int network = -1;                            /* the socket of the DHCP server */
static struct camera {
    int number, video, selector, streaming;
    struct uvc_control probe, commit;
    struct { void *start; size_t length; } buffers[4];
    unsigned count, used;
} cameras[CAMERAS] = { { .video = -1 }, { .number = 1, .video = -1 } };
static struct {
    pthread_t thread;
    pthread_mutex_t lock;
    int card, running;
    volatile int stop;
    int16_t heard[RATE / 25];                       /* 40 ms of the microphone */
    unsigned count;
    struct pcm *out, *in;                           /* to the PC, from the PC */
} sound = { .lock = PTHREAD_MUTEX_INITIALIZER };
static uint8_t *frame;

/* ---- files ---- */

static int write_data(const char *path, const void *data, size_t size)
{
    int fd = open(path, O_WRONLY | O_CLOEXEC);
    ssize_t n = fd < 0 ? -1 : write(fd, data, size);
    int error = errno;

    if (fd >= 0)
        close(fd);
    if (n != (ssize_t)size) {
        LOG("%s: %s", path, strerror(error));
        errno = error;
        return -1;
    }
    return 0;
}

static int __attribute__((format(printf, 2, 3))) set(const char *path, const char *format, ...)
{
    char value[128];
    va_list args;

    va_start(args, format);
    vsnprintf(value, sizeof(value), format, args);
    va_end(args);
    return write_data(path, value, strlen(value));
}

static int make_dir(const char *path)
{
    if (!mkdir(path, 0755) || errno == EEXIST)
        return 0;
    LOG("mkdir %s: %s", path, strerror(errno));
    return -1;
}

static int make_link(const char *target, const char *path)
{
    if (!symlink(target, path))
        return 0;
    LOG("link %s: %s", path, strerror(errno));
    return -1;
}

static void read_line(const char *path, char *value, size_t size)
{
    int fd = open(path, O_RDONLY | O_CLOEXEC);
    ssize_t n = fd < 0 ? -1 : read(fd, value, size - 1);

    if (fd >= 0)
        close(fd);
    value[n < 0 ? 0 : n] = 0;
    value[strcspn(value, "\n")] = 0;
}

static int64_t now_ms(void)
{
    struct timespec t;

    clock_gettime(CLOCK_MONOTONIC, &t);
    return t.tv_sec * 1000LL + t.tv_nsec / 1000000;
}

/* ---- messages ---- */

static void put16(uint8_t *p, unsigned v) { p[0] = v >> 8; p[1] = v; }

static void reply(char type, const void *data, size_t size)
{
    uint8_t message[256] = { type, 0, 0, size >> 8, size };

    if (size > sizeof(message) - 5)
        return;
    memcpy(message + 5, data, size);
    if (send(client, message, size + 5, MSG_NOSIGNAL) < 0)
        LOG("send: %s", strerror(errno));
}

static void reply_error(const char *text)
{
    LOG("%s", text);
    reply('E', text, strlen(text));
}

/* Reads everything, and the file that may come with the first byte */
static int receive(void *data, size_t size, int *file)
{
    size_t done = 0;

    while (done < size) {
        char control[CMSG_SPACE(sizeof(int))];
        struct iovec io = { (uint8_t *)data + done, size - done };
        struct msghdr message = { .msg_iov = &io, .msg_iovlen = 1,
                                  .msg_control = control, .msg_controllen = sizeof(control) };
        ssize_t n = recvmsg(client, &message, MSG_CMSG_CLOEXEC);
        struct cmsghdr *c;

        if (n < 0 && errno == EINTR)
            continue;
        if (n <= 0)
            return -1;
        c = CMSG_FIRSTHDR(&message);
        if (c && c->cmsg_level == SOL_SOCKET && c->cmsg_type == SCM_RIGHTS) {
            int fd;

            memcpy(&fd, CMSG_DATA(c), sizeof(fd));
            if (file && *file < 0)
                *file = fd;
            else
                close(fd);
        }
        done += n;
    }
    return 0;
}

/* ---- reports through FunctionFS ---- */

static void *writer_thread(void *data)
{
    struct writer *w = data;
    uint8_t report[sizeof(w->queue[0])];

    pthread_mutex_lock(&w->lock);
    for (;;) {
        while (!w->count && !w->stop)
            pthread_cond_wait(&w->wake, &w->lock);
        if (w->stop)
            break;
        memcpy(report, w->queue[0], w->size);
        memmove(w->queue, w->queue + 1, --w->count * sizeof(report));
        pthread_mutex_unlock(&w->lock);
        /* Ends when the PC took it, or when the port is given back. EAGAIN: no PC */
        if (write(w->file, report, w->size) < 0 && errno != ESHUTDOWN && errno != EINTR && errno != EAGAIN)
            LOG("report: %s", strerror(errno));
        pthread_mutex_lock(&w->lock);
    }
    pthread_mutex_unlock(&w->lock);
    return NULL;
}

static void write_later(struct writer *w, const void *report)
{
    if (w->file < 0)
        return;
    pthread_mutex_lock(&w->lock);
    /* Only the newest place counts, but no finger or button comes or goes unseen. A full queue: the PC sleeps */
    if (w->count && w->same(report, w->queue[w->count - 1]))
        w->count--;
    else if (w->count == ARRAY_SIZE(w->queue))
        w->count = 0;
    memcpy(w->queue[w->count++], report, w->size);
    pthread_cond_signal(&w->wake);
    pthread_mutex_unlock(&w->lock);
}

static int start_writer(struct writer *w, const char *path, size_t size, int (*same)(const void *, const void *))
{
    w->file = open(path, O_RDWR | O_NONBLOCK | O_CLOEXEC);
    w->stop = w->count = 0;
    w->size = size;
    w->same = same;
    if (w->file >= 0 && !pthread_create(&w->thread, NULL, writer_thread, w))
        return 0;
    if (w->file >= 0)
        close(w->file);
    w->file = -1;
    return -1;
}

/* The gadget must be off: this wakes the thread up */
static void stop_writer(struct writer *w)
{
    if (w->file < 0)
        return;
    pthread_mutex_lock(&w->lock);
    w->stop = 1;
    pthread_cond_signal(&w->wake);
    pthread_mutex_unlock(&w->lock);
    pthread_join(w->thread, NULL);
    close(w->file);
    w->file = -1;
}

/* ---- webcam ---- */

static void video_off(struct camera *c)
{
    enum v4l2_buf_type type = V4L2_BUF_TYPE_VIDEO_OUTPUT;
    struct v4l2_requestbuffers request = { .type = type, .memory = V4L2_MEMORY_MMAP };
    uint8_t closed[7] = { c->number };
    unsigned i;

    if (!c->streaming)
        return;
    c->streaming = 0;
    ioctl(c->video, VIDIOC_STREAMOFF, &type);
    for (i = 0; i < c->count; i++)
        munmap(c->buffers[i].start, c->buffers[i].length);
    c->count = 0;
    ioctl(c->video, VIDIOC_REQBUFS, &request);
    reply('R', closed, sizeof(closed));
}

static void video_on(struct camera *c)
{
    enum v4l2_buf_type type = V4L2_BUF_TYPE_VIDEO_OUTPUT;
    struct v4l2_requestbuffers request = { .count = ARRAY_SIZE(c->buffers), .type = type,
                                           .memory = V4L2_MEMORY_MMAP };
    const int size = c->commit.frame - 1;
    struct v4l2_format format = { .type = type };
    uint8_t opened[7] = { c->number };

    video_off(c);
    format.fmt.pix.width = sizes[size].width;
    format.fmt.pix.height = sizes[size].height;
    format.fmt.pix.pixelformat = V4L2_PIX_FMT_MJPEG;
    format.fmt.pix.sizeimage = sizes[size].max_size;
    /* The kernel answers VIDIOC_REQBUFS with the number of buffers */
    if (ioctl(c->video, VIDIOC_S_FMT, &format) < 0 || ioctl(c->video, VIDIOC_REQBUFS, &request) < 0) {
        LOG("webcam buffers: %s", strerror(errno));
        return;
    }
    for (c->count = 0; c->count < request.count; c->count++) {
        struct v4l2_buffer b = { .index = c->count, .type = type, .memory = V4L2_MEMORY_MMAP };
        void *start = MAP_FAILED;

        if (!ioctl(c->video, VIDIOC_QUERYBUF, &b))
            start = mmap(NULL, b.length, PROT_READ | PROT_WRITE, MAP_SHARED, c->video, b.m.offset);
        if (start == MAP_FAILED) {
            LOG("webcam buffer %u: %s", c->count, strerror(errno));
            break;
        }
        c->buffers[c->count].start = start;
        c->buffers[c->count].length = b.length;
    }
    c->used = 0;
    c->streaming = 1;
    if (!c->count || ioctl(c->video, VIDIOC_STREAMON, &type)) {
        LOG("webcam start: %s", strerror(errno));
        video_off(c);
        return;
    }
    LOG("webcam %d: %ux%u, %u pictures per second", c->number, sizes[size].width, sizes[size].height,
        10000000 / c->commit.interval);
    put16(opened + 1, sizes[size].width);
    put16(opened + 3, sizes[size].height);
    put16(opened + 5, 10000000 / c->commit.interval);
    reply('R', opened, sizeof(opened));
}

/* A picture that comes while all the buffers wait for the PC is lost, the next one is newer anyway */
static void video_frame(struct camera *c, const uint8_t *picture, size_t size)
{
    struct v4l2_buffer b = { .type = V4L2_BUF_TYPE_VIDEO_OUTPUT, .memory = V4L2_MEMORY_MMAP };

    if (!c->streaming || !size || size > c->buffers[0].length)
        return;
    if (c->used < c->count)
        b.index = c->used;
    else if (ioctl(c->video, VIDIOC_DQBUF, &b))
        return;
    memcpy(c->buffers[b.index].start, picture, size);
    b = (struct v4l2_buffer){ .index = b.index, .type = V4L2_BUF_TYPE_VIDEO_OUTPUT,
                              .memory = V4L2_MEMORY_MMAP, .bytesused = size, .field = V4L2_FIELD_NONE };
    if (ioctl(c->video, VIDIOC_QBUF, &b))
        LOG("webcam picture: %s", strerror(errno));
    else if (c->used < c->count)
        c->used++;
}

static void fill_control(struct uvc_control *c, unsigned frame_index, uint32_t interval)
{
    unsigned i = 0;

    if (frame_index < 1)
        frame_index = 1;
    if (frame_index > ARRAY_SIZE(sizes))
        frame_index = ARRAY_SIZE(sizes);
    while (i < ARRAY_SIZE(intervals) - 1 && interval > intervals[i])
        i++;
    memset(c, 0, sizeof(*c));
    c->hint = 1;
    c->format = 1;
    c->frame = frame_index;
    c->interval = intervals[i];
    c->max_frame_size = sizes[frame_index - 1].max_size;
    c->max_payload = 1024;
}

/* The camera of the tablet does all this by itself: these answers only keep the PC happy */
static int camera_control(const struct usb_ctrlrequest *req, uint8_t *data)
{
    const int entity = req->wIndex >> 8, selector = req->wValue >> 8;
    const int request = req->bRequest;

    if (entity == 1 && selector == 2) {             /* automatic exposure */
        data[0] = request == 0x86 ? 3 : 2;
        return 1;
    }
    if (entity == 2 && selector == 2) {             /* brightness: 0 to 255, in steps of 1 */
        static const uint8_t value[] = { 127, 0, 255, 1, 2, 3, 127 };

        if (request >= 0x81 && request <= 0x87)
            data[0] = value[request - 0x81];
        return request == 0x86 ? 1 : 2;
    }
    if (entity == 0 && selector == 2) {             /* reason of the last refusal: unknown control */
        data[0] = request == 0x86 ? 1 : 6;
        return 1;
    }
    return -1;
}

static void video_setup(struct camera *c, const struct usb_ctrlrequest *req)
{
    struct uvc_request_data answer = { .length = -1 };
    const int selector = req->wValue >> 8;

    c->selector = 0;
    if ((req->bRequestType & (USB_TYPE_MASK | USB_RECIP_MASK)) != (USB_TYPE_CLASS | USB_RECIP_INTERFACE)) {
        /* refused */
    } else if (!(req->wIndex & 1)) {                /* control interface: see add_all() */
        answer.length = camera_control(req, answer.data);
    } else if (selector == 1 || selector == 2) {    /* probe or commit */
        answer.length = sizeof(c->probe);
        switch (req->bRequest) {
        case 0x01:                                  /* SET_CUR */
            c->selector = selector;
            break;
        case 0x81:                                  /* GET_CUR */
            memcpy(answer.data, selector == 1 ? &c->probe : &c->commit, sizeof(c->probe));
            break;
        case 0x82:                                  /* GET_MIN */
        case 0x87:                                  /* GET_DEF */
            fill_control((struct uvc_control *)answer.data, 1, intervals[0]);
            break;
        case 0x83:                                  /* GET_MAX */
            fill_control((struct uvc_control *)answer.data, ARRAY_SIZE(sizes),
                         intervals[ARRAY_SIZE(intervals) - 1]);
            break;
        case 0x84:                                  /* GET_RES */
            break;
        case 0x85:                                  /* GET_LEN */
            answer.data[0] = sizeof(c->probe);
            answer.length = 2;
            break;
        case 0x86:                                  /* GET_INFO: can be read and set */
            answer.data[0] = 3;
            answer.length = 1;
            break;
        default:
            answer.length = -1;
        }
    }
    if (ioctl(c->video, UVCIOC_SEND_RESPONSE, &answer))
        LOG("webcam answer: %s", strerror(errno));
}

static void video_data(struct camera *c, const struct uvc_request_data *data)
{
    struct uvc_control asked;

    if (!c->selector || data->length < 8)
        return;
    memset(&asked, 0, sizeof(asked));
    memcpy(&asked, data->data, sizeof(asked));
    fill_control(c->selector == 1 ? &c->probe : &c->commit, asked.frame, asked.interval);
    c->selector = 0;
}

static void video_events(struct camera *c)
{
    struct v4l2_event event;

    while (c->video >= 0 && !ioctl(c->video, VIDIOC_DQEVENT, &event)) {
        switch (event.type) {
        case UVC_EVENT_SETUP: {
            struct usb_ctrlrequest req;

            memcpy(&req, event.u.data, sizeof(req));
            video_setup(c, &req);
            break;
        }
        case UVC_EVENT_DATA: {
            struct uvc_request_data data;

            memcpy(&data, event.u.data, sizeof(data));
            video_data(c, &data);
            break;
        }
        case UVC_EVENT_STREAMON:
            video_on(c);
            break;
        case UVC_EVENT_STREAMOFF:
        case UVC_EVENT_DISCONNECT:
            video_off(c);
            break;
        }
    }
}

/* ---- touchpad ---- */

static void set_input_mode(uint8_t mode)
{
    uint8_t precise = mode == 3 && (switches & 1);

    if (precise != (input_mode == 3 && touchpad >= 0))
        reply('T', &precise, 1);
    input_mode = precise ? 3 : 0;
}

static int same_fingers(const void *first, const void *second)
{
    const struct touch *a = first, *b = second;
    int i;

    if (a->count != b->count)
        return 0;
    for (i = 0; i < FINGERS; i++)
        if (a->fingers[i].state != b->fingers[i].state)
            return 0;
    return 1;
}

static void touchpad_fingers(const uint8_t *data)
{
    struct touch t = { .number = TOUCH };

    if (input_mode != 3)
        return;
    memcpy(&t.number + 1, data, sizeof(t) - 1);
    write_later(&fingers, &t);
}

static void touchpad_setup(const struct usb_ctrlrequest *req)
{
    static const uint8_t hid[] = { HID_DESC };
    const int type = req->wValue >> 8, number = req->wValue & 0xff;
    uint8_t report[257] = { number }, data[64];
    const void *answer = NULL;
    size_t size = 0;

    if (req->bRequestType == 0x81 && req->bRequest == USB_REQ_GET_DESCRIPTOR) {
        answer = type == 0x22 ? touchpad_desc : type == 0x21 ? hid : NULL;
        size = type == 0x22 ? sizeof(touchpad_desc) : sizeof(hid);
    } else if (req->bRequestType == 0xa1 && req->bRequest == 1 && type == 3) { /* GET_REPORT of a feature */
        size = 2;
        answer = report;
        if (number == ABILITIES)
            report[1] = 2 << 4 | FINGERS;           /* 2: the buttons are not in the touchpad */
        else if (number == INPUT_MODE)
            report[1] = input_mode;
        else if (number == SWITCHES)
            report[1] = switches;
        else if (number == CERTIFICATE)
            memcpy(report + 1, certificate, sizeof(certificate)), size = sizeof(report);
        else
            answer = NULL;
    } else if (req->bRequestType == 0x21 && req->bRequest == 9 && type == 3 && /* SET_REPORT of a feature */
               (number == INPUT_MODE || number == SWITCHES) && req->wLength <= sizeof(data)) {
        if (read(touchpad, data, req->wLength) < 2)
            return;
        if (number == SWITCHES)
            switches = data[1] & 3;
        set_input_mode(number == INPUT_MODE ? data[1] : input_mode);
        return;
    } else if (req->bRequestType == 0x21 && req->bRequest == 10) { /* SET_IDLE */
        (void)!read(touchpad, data, 0);
        return;
    }
    /* An answer in the wrong direction is a refusal */
    if (!(req->bRequestType & USB_DIR_IN))
        (void)!write(touchpad, data, 0);
    else if (!answer)
        (void)!read(touchpad, data, 0);
    else if (write(touchpad, answer, size < req->wLength ? size : req->wLength) < 0)
        LOG("touchpad answer: %s", strerror(errno));
}

static void touchpad_events(void)
{
    struct usb_functionfs_event events[4];
    ssize_t n = read(touchpad, events, sizeof(events));
    int i;

    for (i = 0; i < n / (ssize_t)sizeof(events[0]); i++) {
        switch (events[i].type) {
        case FUNCTIONFS_SETUP:
            touchpad_setup(&events[i].u.setup);
            break;
        case FUNCTIONFS_ENABLE:
        case FUNCTIONFS_DISABLE:
            /* A new start of the PC: it may be a BIOS now */
            set_input_mode(0);
            switches = 3;
            break;
        }
    }
}

static int add_touchpad(void)
{
#define INTERFACE USB_DT_INTERFACE_SIZE, USB_DT_INTERFACE, 0, 0, 1, USB_CLASS_HID, 0, 0, 0, HID_DESC
#define ENDPOINT(interval) \
    USB_DT_ENDPOINT_SIZE, USB_DT_ENDPOINT, USB_DIR_IN | 1, USB_ENDPOINT_XFER_INT, 64, 0, interval
    static const uint8_t full[] = { INTERFACE, ENDPOINT(1) }, high[] = { INTERFACE, ENDPOINT(4) };
    struct __attribute__((packed)) {
        struct usb_functionfs_descs_head_v2 head;
        uint32_t full_count, high_count;
        uint8_t full[sizeof(full)], high[sizeof(high)];
    } descs = {
        { FUNCTIONFS_DESCRIPTORS_MAGIC_V2, sizeof(descs), FUNCTIONFS_HAS_FS_DESC | FUNCTIONFS_HAS_HS_DESC },
        3, 3, {0}, {0},
    };
    const struct usb_functionfs_strings_head strings = { FUNCTIONFS_STRINGS_MAGIC, sizeof(strings), 0, 0 };

    memcpy(descs.full, full, sizeof(full));
    memcpy(descs.high, high, sizeof(high));
    input_mode = 0;
    switches = 3;
    touchpad = open(TOUCHPAD_FILES "/ep0", O_RDWR | O_NONBLOCK | O_CLOEXEC);
    if (touchpad < 0 || write(touchpad, &descs, sizeof(descs)) < 0 ||
        write(touchpad, &strings, sizeof(strings)) < 0 || make_link(TOUCHPAD, G "/configs/c.1/ffs.x605f"))
        return -1;
    return start_writer(&fingers, TOUCHPAD_FILES "/ep1", sizeof(struct touch), same_fingers);
}

static void remove_touchpad(void)
{
    stop_writer(&fingers);
    unlink(G "/configs/c.1/ffs.x605f");
    if (touchpad >= 0)
        close(touchpad);
    touchpad = -1;
    input_mode = 0;
}

/* ---- controller for Xbox ---- */

static int same_buttons(const void *first, const void *second)
{
    return !memcmp(first, second, offsetof(struct xbox, lt));
}

static void *shake_thread(void *unused)
{
    uint8_t data[32];

    (void)unused;
    while (!shake.stop) {
        ssize_t n = read(shake.file, data, sizeof(data));

        /* The other message, 1 3 n, is for the lights around the guide button */
        if (n >= 8 && data[0] == 0 && data[1] == 8)
            reply('U', data + 3, 2);
        else if (n < 0)
            usleep(50000);                          /* no PC yet, or the port is given back */
    }
    return NULL;
}

/* Windows asks what the controller has, Linux only wants an answer */
static void xbox_setup(const struct usb_ctrlrequest *req)
{
    static const uint8_t motors[8] = { 0, 8, 0, 0xff, 0xff };
    struct xbox all = { 0, sizeof(all), { 0xff, 0xf7 }, 0xff, 0xff, -64, -64, -64, -64, { 0 } };
    const int state = req->wValue == 0x0100;
    const size_t size = state ? sizeof(all) : sizeof(motors);

    if ((req->bRequestType & (USB_DIR_IN | USB_TYPE_MASK)) == (USB_DIR_IN | USB_TYPE_VENDOR) &&
        req->bRequest == 1 && (state || !req->wValue)) {
        if (write(xbox, state ? (const void *)&all : motors, size < req->wLength ? size : req->wLength) < 0)
            LOG("controller answer: %s", strerror(errno));
    } else if (req->bRequestType & USB_DIR_IN) {
        (void)!read(xbox, &all, 0);                 /* the wrong direction is a refusal */
    } else {
        (void)!write(xbox, &all, 0);
    }
}

static void xbox_events(void)
{
    struct usb_functionfs_event events[4];
    ssize_t n = read(xbox, events, sizeof(events));
    int i;

    for (i = 0; i < n / (ssize_t)sizeof(events[0]); i++) {
        if (events[i].type == FUNCTIONFS_SETUP)
            xbox_setup(&events[i].u.setup);
        else if (events[i].type == FUNCTIONFS_ENABLE)
            write_later(&buttons, &pad);
    }
}

/* Windows takes it for the name "XUSB10", so that it needs no number of Microsoft. The kernel must let the
 * descriptor of 17 bytes through: since r51 */
static int add_xbox(int kind)
{
#define XBOX_DESCS(in, out) \
    USB_DT_INTERFACE_SIZE, USB_DT_INTERFACE, 0, 0, 2, USB_CLASS_VENDOR_SPEC, 0x5d, 1, 0, \
    17, 0x21, 0x00, 0x01, 0, 0x25, 0x81, 0x14, 0, 0, 0, 0, 0x13, 0x01, 0x08, 0, 0, \
    USB_DT_ENDPOINT_SIZE, USB_DT_ENDPOINT, USB_DIR_IN | 1, USB_ENDPOINT_XFER_INT, 32, 0, in, \
    USB_DT_ENDPOINT_SIZE, USB_DT_ENDPOINT, USB_DIR_OUT | 2, USB_ENDPOINT_XFER_INT, 32, 0, out
    static const uint8_t full[] = { XBOX_DESCS(1, 8) }, high[] = { XBOX_DESCS(4, 7) };
    struct __attribute__((packed)) {
        struct usb_functionfs_descs_head_v2 head;
        uint32_t full_count, high_count, name_count;
        uint8_t full[sizeof(full)], high[sizeof(high)];
        struct usb_os_desc_header name_head;
        struct usb_ext_compat_desc name;
    } descs = {
        .head = { FUNCTIONFS_DESCRIPTORS_MAGIC_V2, sizeof(descs),
                  FUNCTIONFS_HAS_FS_DESC | FUNCTIONFS_HAS_HS_DESC | FUNCTIONFS_HAS_MS_OS_DESC },
        .full_count = 4, .high_count = 4, .name_count = 1,
        .name_head = { .dwLength = sizeof(descs.name_head) + sizeof(descs.name), .bcdVersion = 1, .wIndex = 4,
                       .bCount = 1 },
        .name = { .Reserved1 = 1, .CompatibleID = "XUSB10" },
    };
    const struct usb_functionfs_strings_head strings = { FUNCTIONFS_STRINGS_MAGIC, sizeof(strings), 0, 0 };

    memcpy(descs.full, full, sizeof(full));
    memcpy(descs.high, high, sizeof(high));
    descs.full[USB_DT_INTERFACE_SIZE + 4] = descs.high[USB_DT_INTERFACE_SIZE + 4] = kind;
    xbox = open(XBOX_FILES "/ep0", O_RDWR | O_NONBLOCK | O_CLOEXEC);
    if (xbox < 0 || write(xbox, &descs, sizeof(descs)) < 0 || write(xbox, &strings, sizeof(strings)) < 0 ||
        make_link(XBOX, G "/configs/c.1/ffs.x605f_pad") || set(G "/os_desc/b_vendor_code", "0x20\n") ||
        set(G "/os_desc/qw_sign", "MSFT100") || set(G "/os_desc/use", "1\n") ||
        make_link(G "/configs/c.1", G "/os_desc/c.1") ||
        start_writer(&buttons, XBOX_FILES "/ep1", sizeof(struct xbox), same_buttons))
        return -1;
    shake.stop = 0;
    shake.file = open(XBOX_FILES "/ep2", O_RDWR | O_NONBLOCK | O_CLOEXEC);
    if (shake.file >= 0 && !pthread_create(&shake.thread, NULL, shake_thread, NULL))
        return 0;
    if (shake.file >= 0)
        close(shake.file);
    shake.file = -1;
    return -1;
}

static void remove_xbox(void)
{
    stop_writer(&buttons);
    if (shake.file >= 0) {
        shake.stop = 1;
        pthread_join(shake.thread, NULL);
        close(shake.file);
        shake.file = -1;
    }
    if (!unlink(G "/os_desc/c.1"))
        set(G "/os_desc/use", "0\n");
    unlink(G "/configs/c.1/ffs.x605f_pad");
    if (xbox >= 0)
        close(xbox);
    xbox = -1;
}

enum { KEYBOARD, MOUSE, OTHER, MEDIA, PLACE, REPORTS };
static void send_report(int which, int fd, const uint8_t *data, size_t size);
static void forget_late_reports(void);

static void pad_state(const uint8_t *data)
{
    /* Buttons of the HID gamepad for each bit of the Xbox one, from the start button on */
    static const uint8_t places[16] = { 0, 0, 0, 0, 12, 11, 14, 15, 7, 8, 13, 0, 1, 2, 4, 5 };
    /* For up, down, left and right together */
    static const uint8_t hats[16] = { 8, 0, 4, 8, 6, 7, 5, 6, 2, 1, 3, 2, 8, 0, 4, 8 };
    struct gamepad report = { 0 };
    int i;

    pad.size = sizeof(pad);
    memcpy(pad.buttons, data, offsetof(struct xbox, end) - offsetof(struct xbox, buttons));
    write_later(&buttons, &pad);
    if (gamepad < 0)
        return;
    for (i = 4; i < 16; i++)
        if (places[i] && pad.buttons[i / 8] >> i % 8 & 1)
            report.buttons |= 1 << (places[i] - 1);
    report.hat = hats[pad.buttons[0] & 15];
#define AXIS(v) ((v) < -32767 ? -32767 : (v))
    report.x = AXIS(pad.lx);
    report.y = -AXIS(pad.ly);
    report.z = AXIS(pad.rx);
    report.rz = -AXIS(pad.ry);
    report.gas = pad.rt;
    report.brake = pad.lt;
    send_report(OTHER, gamepad, (const uint8_t *)&report, sizeof(report));
}

/* 50 ms. The PC may already ask what the touchpad or the controller is, and waits 5 seconds at most */
static void wait_a_little(void)
{
    const int64_t end = now_ms() + 50;
    int64_t left;

    while ((left = end - now_ms()) > 0) {
        struct pollfd p[] = { { touchpad, POLLIN, 0 }, { xbox, POLLIN, 0 } };

        if (poll(p, ARRAY_SIZE(p), left) <= 0)
            continue;
        if (p[0].revents & POLLIN)
            touchpad_events();
        if (p[1].revents & POLLIN)
            xbox_events();
        if ((p[0].revents | p[1].revents) & ~POLLIN)
            usleep(left * 1000);
    }
}

/* ---- sound ---- */

/* The number of the sound card that the kernel made for this gadget */
static int find_card(const char *name)
{
    char path[64], id[32];
    int tries, i;

    for (tries = 0; tries < 40; tries++) {
        for (i = 0; i < 32; i++) {
            snprintf(path, sizeof(path), "/sys/class/sound/card%d/id", i);
            read_line(path, id, sizeof(id));
            if (!strncmp(id, name, strlen(name)))
                return i;
        }
        wait_a_little();
    }
    LOG("no sound card %s", name);
    return -1;
}

static void sound_heard(const uint8_t *data, unsigned count)
{
    const unsigned room = ARRAY_SIZE(sound.heard);

    if (count > room)
        return;
    pthread_mutex_lock(&sound.lock);
    /* The clocks of the tablet and of the PC differ a little: the oldest sound goes */
    if (sound.count + count > room) {
        const unsigned old = sound.count + count - room;

        memmove(sound.heard, sound.heard + old, (sound.count - old) * 2);
        sound.count -= old;
    }
    memcpy(sound.heard + sound.count, data, count * 2);
    sound.count += count;
    pthread_mutex_unlock(&sound.lock);
}

/* A picture or a move is worth waiting for, a sound that is late is not */
static void send_sound(const void *data, size_t size)
{
    uint8_t head[5] = { 'A', 0, 0, size >> 8, size };
    struct iovec io[2] = { { head, sizeof(head) }, { (void *)data, size } };
    struct msghdr message = { .msg_iov = io, .msg_iovlen = 2 };

    (void)!sendmsg(client, &message, MSG_NOSIGNAL | MSG_DONTWAIT);
}

static void *sound_thread(void *unused)
{
    /* At rest it wakes up less often, so more silence waits for the PC */
    enum { AHEAD = RATE / 100, AHEAD_AT_REST = RATE * 3 / 100 };
    static const int16_t silence[AHEAD_AT_REST];
    struct pcm *out = sound.out, *in = sound.in;
    int16_t data[RATE / 100 * 2];
    int64_t listens = -1000, plays = -1000;
    unsigned written = 0, taken = 0;
    int state = 0;

    (void)unused;
    while (!sound.stop) {
        const int64_t now = now_ms();
        const unsigned ahead = state ? AHEAD : AHEAD_AT_REST;
        struct timespec time;
        unsigned room, n;
        uint8_t next;

        /* The PC takes the sound when it listens, and only then. Never write more than what fits: that would wait */
        if (pcm_get_htimestamp(out, &room, &time)) {
            pcm_stop(out);
            pcm_write(out, silence, ahead * 2);
            written = taken = ahead;
        } else {
            const unsigned waits = pcm_get_buffer_size(out) - room;

            if (written - waits != taken) {
                taken = written - waits;
                listens = now;
            }
            pthread_mutex_lock(&sound.lock);
            n = sound.count < room ? sound.count : room;
            if (n > ARRAY_SIZE(data))
                n = ARRAY_SIZE(data);
            memcpy(data, sound.heard, n * 2);
            sound.count -= n;
            memmove(sound.heard, sound.heard + n, sound.count * 2);
            pthread_mutex_unlock(&sound.lock);
            if (n)
                pcm_write(out, data, n * 2);
            written += n;
            /* Nothing heard in time */
            if (waits + n < ahead) {
                n = ahead - waits - n;
                pcm_write(out, silence, n * 2);
                written += n;
            }
        }

        if (pcm_get_htimestamp(in, &n, &time)) {
            pcm_stop(in);
            pcm_start(in);
        } else {
            while (n >= RATE / 200) {
                const unsigned part = n < RATE / 100 ? n : RATE / 100;

                if (pcm_read(in, data, part * 4))
                    break;
                send_sound(data, part * 4);
                n -= part;
                plays = now;
            }
        }

        next = (now - listens < 500) | (now - plays < 500) << 1;
        if (next != state) {
            state = next;
            reply('Q', &next, 1);
        }
        usleep(state ? 4000 : 20000);
    }
    pcm_close(out);
    pcm_close(in);
    return NULL;
}

static int add_sound(void)
{
    /* p is what the PC records, c what it plays */
    return make_dir(G "/functions/uac2.0") || set(G "/functions/uac2.0/p_chmask", "1\n") ||
           set(G "/functions/uac2.0/p_srate", "%d\n", RATE) || set(G "/functions/uac2.0/p_ssize", "2\n") ||
           set(G "/functions/uac2.0/c_chmask", "3\n") || set(G "/functions/uac2.0/c_srate", "%d\n", RATE) ||
           set(G "/functions/uac2.0/c_ssize", "2\n") ||
           make_link(G "/functions/uac2.0", G "/configs/c.1/uac2.0") ? -1 : 0;
}

static int start_sound(void)
{
    const struct pcm_config microphone = { .channels = 1, .rate = RATE, .period_size = RATE / 200, .period_count = 8,
                                           .format = PCM_FORMAT_S16_LE, .start_threshold = RATE / 200 };
    const struct pcm_config speakers = { .channels = 2, .rate = RATE, .period_size = RATE / 200, .period_count = 16,
                                         .format = PCM_FORMAT_S16_LE };
    char path[2][32];
    int tries;

    sound.card = find_card("UAC2");
    snprintf(path[0], sizeof(path[0]), "/dev/snd/pcmC%dD0p", sound.card);
    snprintf(path[1], sizeof(path[1]), "/dev/snd/pcmC%dD0c", sound.card);
    for (tries = 0; tries < 60 && (access(path[0], R_OK | W_OK) || access(path[1], R_OK | W_OK)); tries++)
        wait_a_little();
    sound.stop = sound.count = 0;
    if (sound.card < 0)
        return -1;
    sound.out = pcm_open(sound.card, 0, PCM_OUT, (struct pcm_config *)&microphone);
    sound.in = pcm_open(sound.card, 0, PCM_IN, (struct pcm_config *)&speakers);
    if (pcm_is_ready(sound.out) && pcm_is_ready(sound.in))
        sound.running = !pthread_create(&sound.thread, NULL, sound_thread, NULL);
    else
        LOG("sound: %s %s", pcm_get_error(sound.out), pcm_get_error(sound.in));
    if (sound.running)
        return 0;
    pcm_close(sound.out);
    pcm_close(sound.in);
    return -1;
}

static void stop_sound(void)
{
    if (!sound.running)
        return;
    sound.stop = 1;
    pthread_join(sound.thread, NULL);
    sound.running = 0;
}

/* ---- network ---- */

/*
 * For a program that shows the screen of the PC, such as Moonlight. RNDIS: Windows has its driver since Windows 7.
 * Android could share its connection instead, but then the Internet of the PC would go through the tablet. Here the PC
 * gets an address and nothing else: no router and no name server, so it changes nothing to its other networks.
 */
#define NETWORK_NAME "x605f0"
#define TABLET_ADDRESS 0xc0a8cd01                   /* 192.168.205.1 */
#define PC_ADDRESS (TABLET_ADDRESS + 1)
#define LOCAL_NETWORK 97                            /* ROUTE_TABLE_LOCAL_NETWORK of netd: Android has no main table */

struct __attribute__((packed)) dhcp {
    uint8_t op, kind, address_size, hops;
    uint32_t id;
    uint16_t seconds, flags;
    uint32_t client, yours, server, relay;
    uint8_t hardware[16], names[192];
    uint32_t magic;
    uint8_t options[308];
};

static int add_network(void)
{
    /* The addresses are for this cable only. The kernel gives it the class that Windows knows, like Android does */
    return make_dir(NETWORK) || set(NETWORK "/dev_addr", "02:60:5f:00:00:01\n") ||
           set(NETWORK "/host_addr", "02:60:5f:00:00:02\n") ||
           make_link(NETWORK, G "/configs/c.1/rndis.usb0") ? -1 : 0;
}

/* The apps look for the way to the PC in this table first */
static int add_route(int interface)
{
    struct {
        struct nlmsghdr head;
        struct rtmsg route;
        struct rtattr to_head;
        uint32_t to;
        struct rtattr through_head;
        int through;
    } request = {
        { sizeof(request), RTM_NEWROUTE, NLM_F_REQUEST | NLM_F_ACK | NLM_F_CREATE | NLM_F_REPLACE, 1, 0 },
        { .rtm_family = AF_INET, .rtm_dst_len = 24, .rtm_table = LOCAL_NETWORK, .rtm_protocol = RTPROT_STATIC,
          .rtm_scope = RT_SCOPE_LINK, .rtm_type = RTN_UNICAST },
        { RTA_LENGTH(4), RTA_DST }, htonl(TABLET_ADDRESS & 0xffffff00), { RTA_LENGTH(4), RTA_OIF }, interface,
    };
    struct { struct nlmsghdr head; struct nlmsgerr error; uint8_t more[256]; } answer = { .error.error = -EIO };
    int fd = socket(AF_NETLINK, SOCK_RAW | SOCK_CLOEXEC, NETLINK_ROUTE);

    if (fd < 0)
        return -1;
    if (send(fd, &request, sizeof(request), 0) >= 0)
        (void)!recv(fd, &answer, sizeof(answer), 0);
    close(fd);
    errno = -answer.error.error;
    return errno ? -1 : 0;
}

static int open_network(void)
{
    struct sockaddr_in address = { .sin_family = AF_INET, .sin_addr.s_addr = htonl(TABLET_ADDRESS) };
    struct ifreq r = { .ifr_name = "" };
    const int on = 1;

    network = socket(AF_INET, SOCK_DGRAM | SOCK_NONBLOCK | SOCK_CLOEXEC, 0);
    read_line(NETWORK "/ifname", r.ifr_name, sizeof(r.ifr_name));
    if (network < 0 || !r.ifr_name[0])
        return -1;
    /* With its first name, usb0, Android would think that it shares its connection */
    strcpy(r.ifr_newname, NETWORK_NAME);
    if (ioctl(network, SIOCSIFNAME, &r))
        return -1;
    strcpy(r.ifr_name, NETWORK_NAME);
    memcpy(&r.ifr_addr, &address, sizeof(address));
    if (ioctl(network, SIOCSIFADDR, &r))
        return -1;
    address.sin_addr.s_addr = htonl(0xffffff00);
    memcpy(&r.ifr_netmask, &address, sizeof(address));
    if (ioctl(network, SIOCSIFNETMASK, &r))
        return -1;
    r.ifr_flags = IFF_UP | IFF_BROADCAST | IFF_RUNNING | IFF_MULTICAST;
    if (ioctl(network, SIOCSIFFLAGS, &r) || ioctl(network, SIOCGIFINDEX, &r) || add_route(r.ifr_ifindex))
        return -1;
    /* The server of the Wi-Fi hotspot may have the same port on another network */
    address.sin_addr.s_addr = 0;
    address.sin_port = htons(67);
    return setsockopt(network, SOL_SOCKET, SO_REUSEADDR, &on, sizeof(on)) ||
           setsockopt(network, SOL_SOCKET, SO_BROADCAST, &on, sizeof(on)) ||
           setsockopt(network, SOL_SOCKET, SO_BINDTODEVICE, NETWORK_NAME, sizeof(NETWORK_NAME)) ||
           bind(network, (struct sockaddr *)&address, sizeof(address)) ? -1 : 0;
}

/* There is one PC at the end of the cable, and it always gets the same address (RFC 2131) */
static void network_events(void)
{
    enum { DISCOVER = 1, OFFER, REQUEST, DECLINE, ACK, NAK, RELEASE, INFORM };
    struct dhcp m = { 0 };
    struct sockaddr_in to = { .sin_family = AF_INET, .sin_port = htons(68), .sin_addr.s_addr = INADDR_BROADCAST };
    const uint32_t tablet = htonl(TABLET_ADDRESS), pc = htonl(PC_ADDRESS), mask = htonl(0xffffff00);
    const uint32_t lease = htonl(86400);
    uint32_t asked = 0, server = tablet;
    ssize_t n = recv(network, &m, sizeof(m), 0);
    const uint8_t *end = (const uint8_t *)&m + n, *o;
    uint8_t type = 0, *p = m.options;

    if (n <= (ssize_t)offsetof(struct dhcp, options) || m.op != 1 || m.magic != htonl(0x63825363))
        return;
    for (o = m.options; o < end && *o != 255; o += *o ? 2 + o[1] : 1) {
        if (*o && (o + 1 >= end || o + 2 + o[1] > end))
            return;
        if (*o == 53 && o[1] == 1)
            type = o[2];
        else if (*o == 50 && o[1] == 4)
            memcpy(&asked, o + 2, 4);
        else if (*o == 54 && o[1] == 4)
            memcpy(&server, o + 2, 4);
    }
    if (server != tablet || (type != DISCOVER && type != REQUEST && type != INFORM))
        return;
    if (!asked)
        asked = m.client;
    m.yours = type == INFORM || (type == REQUEST && asked != pc) ? 0 : pc;
    type = type == DISCOVER ? OFFER : type == REQUEST && asked != pc ? NAK : ACK;
    m.op = 2;
    m.hops = 0;
    m.seconds = 0;
    m.server = tablet;
    memset(m.names, 0, sizeof(m.names));
    memset(m.options, 0, sizeof(m.options));
#define OPTION(number, value) \
    (p[0] = (number), p[1] = sizeof(value), memcpy(p + 2, &(value), sizeof(value)), p += 2 + sizeof(value))
    OPTION(53, type);
    OPTION(54, tablet);
    if (type != NAK) {
        OPTION(51, lease);
        OPTION(1, mask);
    }
    *p = 255;
    if (sendto(network, &m, sizeof(m), 0, (struct sockaddr *)&to, sizeof(to)) < 0)
        LOG("address for the PC: %s", strerror(errno));
    else if (type == ACK)
        reply('N', &pc, sizeof(pc));
}

/* ---- gadget ---- */

/* Removes what is in the gadget, in the order that the kernel wants. The touchpad of init stays, and G with it */
static void remove_gadget(void)
{
    static const char *const links[] = {
        "configs/c.1/hid.0", "configs/c.1/hid.1", "configs/c.1/hid.2", "configs/c.1/hid.3",
        "configs/c.1/hid.4",
        "configs/c.1/mass_storage.0", "configs/c.1/midi.0", "configs/c.1/uac2.0",
        "configs/c.1/uvc.0", "configs/c.1/uvc.1", "configs/c.1/rndis.usb0",
    };
    static const char *const camera_links[] = {
        "control/class/fs/h", "control/class/ss/h", "streaming/class/fs/h", "streaming/class/hs/h",
        "streaming/class/ss/h", "streaming/header/h/m",
    };
    static const char *const camera_dirs[] = {
        "streaming/header/h", "streaming/mjpeg/m/f1", "streaming/mjpeg/m/f2", "streaming/mjpeg/m", "control/header/h",
    };
    static const char *const dirs[] = {
        "functions/hid.0", "functions/hid.1", "functions/hid.2", "functions/hid.3", "functions/hid.4",
        "functions/mass_storage.0", "functions/midi.0", "functions/uac2.0", "functions/uvc.0", "functions/uvc.1",
        "functions/rndis.usb0", "configs/c.1/strings/0x409", "configs/c.1", "strings/0x409",
    };
    char path[128];
    unsigned i, c;

    if (access(G "/configs/c.1", F_OK))
        return;
    set(G "/UDC", "none\n");
    remove_touchpad();
    remove_xbox();
#define IN_GADGET(format, ...) (snprintf(path, sizeof(path), G "/" format, __VA_ARGS__), path)
    for (i = 0; i < ARRAY_SIZE(links); i++)
        unlink(IN_GADGET("%s", links[i]));
    for (c = 0; c < CAMERAS; c++) {
        for (i = 0; i < ARRAY_SIZE(camera_links); i++)
            unlink(IN_GADGET("functions/uvc.%u/%s", c, camera_links[i]));
        for (i = 0; i < ARRAY_SIZE(camera_dirs); i++)
            if (rmdir(IN_GADGET("functions/uvc.%u/%s", c, camera_dirs[i])) && errno != ENOENT)
                LOG("rmdir %s: %s", path, strerror(errno));
    }
    for (i = 0; i < ARRAY_SIZE(dirs); i++)
        if (rmdir(IN_GADGET("%s", dirs[i])) && errno != ENOENT)
            LOG("rmdir %s: %s", path, strerror(errno));
    if (access(TOUCHPAD, F_OK) && access(XBOX, F_OK) && rmdir(G))
        LOG("rmdir " G ": %s", strerror(errno));
}

/* The gadget that Android uses now. Its init scripts have two of them, g1 and g2 */
static void take_port(void)
{
    DIR *d = opendir(GADGETS);
    struct dirent *e;

    while (d && (e = readdir(d))) {
        char path[320], value[sizeof(udc)];

        if (e->d_name[0] == '.' || !strcmp(e->d_name, NAME) || strlen(e->d_name) >= sizeof(android_gadget))
            continue;
        snprintf(path, sizeof(path), GADGETS "/%s/UDC", e->d_name);
        read_line(path, value, sizeof(value));
        if (!value[0])
            continue;
        strcpy(android_gadget, e->d_name);
        port_taken = 1;
        set(path, "none\n");
    }
    if (d)
        closedir(d);
    if (bind_again)
        port_taken = 1;
    bind_again = 0;
}

/*
 * Without its USB port, adbd gives up and starts again every second, and each time init tries to bind the gadget of
 * Android to the busy port. x605f_usbd.rc stops it, as init does when the user turns ADB off. Not when it also listens
 * to the network.
 */
static void stop_adb(int keep)
{
    keep |= property_get_int32("service.adb.tcp.port", 0) > 0;
    if (adb_waits == !keep)
        return;
    adb_waits = !keep;
    property_set("vendor.x605f.usb_mode", keep ? "adb" : "1");
}

static void bind_android(void)
{
    char path[128], value[sizeof(udc)];
    int fd;

    snprintf(path, sizeof(path), GADGETS "/%s/UDC", android_gadget);
    read_line(path, value, sizeof(value));
    /* Android may have configured it again in the meantime. Then the port was busy, and it is not bound. While ADB
     * starts, this fails: init does it when ADB is ready */
    if (value[0] || (fd = open(path, O_WRONLY | O_CLOEXEC)) < 0)
        return;
    (void)!write(fd, udc, strlen(udc));
    close(fd);
}

static void give_port_back(void)
{
    char config[PROPERTY_VALUE_MAX];

    if (adb_waits) {
        /* The user may have turned ADB on or off in the meantime */
        property_get("sys.usb.config", config, "");
        property_set("vendor.x605f.usb_mode", strstr(config, "adb") ? "adb" : "0");
    }
    if (port_taken) {
        bind_android();
        bind_again = adb_waits ? now_ms() + 5000 : 0;
    }
    adb_waits = port_taken = 0;
}

static void find_udc(void)
{
    DIR *d = opendir("/sys/class/udc");
    struct dirent *e;

    udc[0] = 0;
    while (d && (e = readdir(d)))
        if (e->d_name[0] != '.')
            snprintf(udc, sizeof(udc), "%.100s", e->d_name);
    if (d)
        closedir(d);
}

static int make_gadget(int product, int class, const char *name)
{
    char serial[64];

    find_udc();
    if (!udc[0])
        return -1;
    remove_gadget();
    snprintf(serial, sizeof(serial), "X605F%04x", product);
    /* 0x1d6b: Linux Foundation, for the gadgets of the kernel. The product changes with what the tablet is,
     * so that Windows does not mix up the drivers. */
    return make_dir(G) || set(G "/idVendor", "0x1d6b\n") || set(G "/idProduct", "0x%04x\n", product) ||
           set(G "/bcdDevice", "0x0100\n") || set(G "/bcdUSB", "0x0200\n") ||
           set(G "/bDeviceClass", "0x%02x\n", class) || set(G "/bDeviceSubClass", class ? "2\n" : "0\n") ||
           set(G "/bDeviceProtocol", class ? "1\n" : "0\n") ||
           make_dir(G "/strings/0x409") || set(G "/strings/0x409/manufacturer", "Lenovo\n") ||
           set(G "/strings/0x409/product", "%s\n", name) || set(G "/strings/0x409/serialnumber", "%s\n", serial) ||
           make_dir(G "/configs/c.1") || set(G "/configs/c.1/MaxPower", "500\n") ||
           make_dir(G "/configs/c.1/strings/0x409") ||
           set(G "/configs/c.1/strings/0x409/configuration", "%s\n", name) ? -1 : 0;
}

static int bind_gadget(void)
{
    take_port();
    return set(G "/UDC", "%s\n", udc);
}

static int add_hid(int index, int protocol, int length, const uint8_t *desc, size_t size)
{
    char dir[64], path[96], link[96];

    snprintf(dir, sizeof(dir), G "/functions/hid.%d", index);
    snprintf(link, sizeof(link), G "/configs/c.1/hid.%d", index);
    if (make_dir(dir))
        return -1;
#define HID(name) (snprintf(path, sizeof(path), "%s/" name, dir), path)
    /* Without the out endpoint the lights come as they do for a common keyboard: a BIOS expects that */
    return set(HID("protocol"), "%d\n", protocol) || set(HID("subclass"), "%d\n", protocol > 0) ||
           set(HID("report_length"), "%d\n", length) || set(HID("no_out_endpoint"), "1\n") ||
           write_data(HID("report_desc"), desc, size) || make_link(dir, link) ? -1 : 0;
}

/* The kernel makes the device when the gadget is bound, ueventd gives it its owner a little later */
static int open_hid(int index)
{
    char path[96], number[32];
    unsigned major, minor;
    int tries, fd = -1;

    snprintf(path, sizeof(path), G "/functions/hid.%d/dev", index);
    read_line(path, number, sizeof(number));
    if (sscanf(number, "%u:%u", &major, &minor) != 2)
        return -1;
    snprintf(path, sizeof(path), "/dev/hidg%u", minor);
    for (tries = 0; tries < 60 && fd < 0; tries++) {
        fd = open(path, O_RDWR | O_NONBLOCK | O_CLOEXEC);
        if (fd < 0)
            wait_a_little();
    }
    if (fd < 0)
        LOG("%s: %s", path, strerror(errno));
    return fd;
}

/* The keyboard and the mouse of the PC. They know no more than what a BIOS understands */
static int add_keyboard_and_mouse(void)
{
    return add_hid(0, 1, 8, keyboard_desc, sizeof(keyboard_desc)) || add_hid(1, 2, 5, mouse_desc, sizeof(mouse_desc));
}

static int add_midi(void)
{
    return make_dir(G "/functions/midi.0") || set(G "/functions/midi.0/id", NAME) ||
           make_link(G "/functions/midi.0", G "/configs/c.1/midi.0");
}

static int open_midi(void)
{
    char path[32];
    int tries;

    snprintf(path, sizeof(path), "/dev/snd/midiC%dD0", find_card(NAME));
    for (tries = 0; tries < 60 && midi < 0; tries++) {
        midi = open(path, O_RDWR | O_NONBLOCK | O_CLOEXEC);
        if (midi < 0)
            wait_a_little();
    }
    if (midi < 0)
        LOG("%s: %s", path, strerror(errno));
    return midi < 0 ? -1 : 0;
}

static int add_drive(int file, int cdrom, int writable)
{
    const char *lun = G "/functions/mass_storage.0/lun.0/";
    char path[128], name[32];
#define LUN(name) (snprintf(path, sizeof(path), "%s" name, lun), path)

    snprintf(name, sizeof(name), "/proc/self/fd/%d", file);
    return make_dir(G "/functions/mass_storage.0") || set(G "/functions/mass_storage.0/stall", "0\n") ||
           set(LUN("cdrom"), "%d\n", cdrom) || set(LUN("ro"), "%d\n", cdrom || !writable) ||
           set(LUN("removable"), "1\n") || set(LUN("file"), "%s\n", name) ||
           make_link(G "/functions/mass_storage.0", G "/configs/c.1/mass_storage.0") ? -1 : 0;
}

static int add_camera(int number, int count)
{
    static const char *const names[CAMERAS] = { "TB-X605F front camera", "TB-X605F back camera" };
    char path[128], other[128];
    unsigned i;

#define UVC(name) (snprintf(path, sizeof(path), G "/functions/uvc.%d" name, number), path)
#define UVC2(name) (snprintf(other, sizeof(other), G "/functions/uvc.%d" name, number), other)
    /* The groups of all webcams were the same memory until r51 (Linux 4.20): a second one crashes the kernel. The same
     * update brought the names */
    if (number && access(G "/functions/uvc.0/function_name", F_OK)) {
        errno = EOPNOTSUPP;
        return -1;
    }
    if (make_dir(UVC("")) || set(UVC("/streaming_maxpacket"), "1024\n") ||
        (!access(UVC("/function_name"), F_OK) &&
         set(UVC("/function_name"), "%s", count > 1 ? names[number] : "TB-X605F camera")) ||
        make_dir(UVC("/control/header/h")) ||
        /* 1.0: the kernel says 1.5, where the PC wants more than struct uvc_control */
        set(UVC("/control/header/h/bcdUVC"), "0x0100\n") ||
        make_link(UVC("/control/header/h"), UVC2("/control/class/fs/h")) ||
        make_link(UVC("/control/header/h"), UVC2("/control/class/ss/h")) ||
        make_dir(UVC("/streaming/mjpeg/m")))
        return -1;
    for (i = 0; i < ARRAY_SIZE(sizes); i++) {
        const unsigned width = sizes[i].width, height = sizes[i].height;
        char size[128];

#define SIZE(name) (snprintf(size, sizeof(size), G "/functions/uvc.%d/streaming/mjpeg/m/f%u" name, number, i + 1), size)
        if (make_dir(SIZE("")) || set(SIZE("/wWidth"), "%u\n", width) || set(SIZE("/wHeight"), "%u\n", height) ||
            set(SIZE("/dwMinBitRate"), "%u\n", width * height * 8) ||
            set(SIZE("/dwMaxBitRate"), "%u\n", width * height * 60) ||
            set(SIZE("/dwMaxVideoFrameBufferSize"), "%u\n", sizes[i].max_size) ||
            set(SIZE("/dwDefaultFrameInterval"), "%u\n", intervals[0]) ||
            set(SIZE("/dwFrameInterval"), "%u\n%u\n%u\n", intervals[0], intervals[1], intervals[2]))
            return -1;
    }
    if (make_dir(UVC("/streaming/header/h")) ||
        make_link(UVC("/streaming/mjpeg/m"), UVC2("/streaming/header/h/m")) ||
        make_link(UVC("/streaming/header/h"), UVC2("/streaming/class/fs/h")) ||
        make_link(UVC("/streaming/header/h"), UVC2("/streaming/class/hs/h")) ||
        make_link(UVC("/streaming/header/h"), UVC2("/streaming/class/ss/h")))
        return -1;
    snprintf(other, sizeof(other), G "/configs/c.1/uvc.%d", number);
    return make_link(UVC(""), other);
}

/* One bit for each /dev/video* of the webcams. The camera of the tablet has some too, and /dev may still have the ones
 * of the last mode: the kernel says here which ones are under its USB gadget */
static uint64_t webcam_devices(void)
{
    DIR *d = opendir(VIDEO_CLASS);
    struct dirent *e;
    uint64_t found = 0;
    char path[300], place[PATH_MAX];
    unsigned n;

    while (d && (e = readdir(d))) {
        if (sscanf(e->d_name, "video%u", &n) != 1 || n >= 64)
            continue;
        snprintf(path, sizeof(path), VIDEO_CLASS "/%s", e->d_name);
        if (realpath(path, place) && strstr(place, "/gadget/video4linux/"))
            found |= 1ULL << n;
    }
    if (d)
        closedir(d);
    return found;
}

/* The kernel makes the devices of the webcams in their order */
static int open_cameras(int count)
{
    struct v4l2_event_subscription sub = { 0 };
    uint64_t added = 0;
    char path[32];
    int i, tries;

    for (tries = 0; tries < 60 && __builtin_popcountll(added) < count; tries++) {
        added = webcam_devices();
        if (__builtin_popcountll(added) < count)
            wait_a_little();
    }
    for (i = 0; i < count; i++, added &= added - 1) {
        struct camera *c = &cameras[i];

        if (!added)
            return -1;
        snprintf(path, sizeof(path), "/dev/video%d", __builtin_ctzll(added));
        for (tries = 0; tries < 60 && c->video < 0; tries++) {
            c->video = open(path, O_RDWR | O_NONBLOCK | O_CLOEXEC);
            if (c->video < 0)
                wait_a_little();
        }
        if (c->video < 0) {
            LOG("%s: %s", path, strerror(errno));
            return -1;
        }
        fill_control(&c->probe, 1, intervals[0]);
        c->commit = c->probe;
        for (sub.type = UVC_EVENT_CONNECT; sub.type <= UVC_EVENT_DATA; sub.type++)
            if (ioctl(c->video, VIDIOC_SUBSCRIBE_EVENT, &sub))
                return -1;
    }
    return 0;
}

/* What the tablet is for the PC: at most one of the first ones, then what comes beside it */
struct mode {
    enum { NONE, HID, TABLET, XBOX_PAD, PAD, GUITAR, MIDI } main;
    int kind;                                       /* of the controller: 1 or 7 */
    int cameras, sound, drive, screen;
    int file, cdrom, writable;
    char type;                                      /* the message that asked for it */
};

static int product_number(const struct mode *m)
{
    static const int mains[] = { 0, 0x0107, 0x0108, 0x0109, 0x010a, 0x010b, 0x010c };
    const int more = m->cameras << 3 | m->sound << 2 | m->drive << 1 | m->screen;

    /* Windows remembers the drivers by number: each set of functions has its own */
    if (!more)
        return mains[m->main];
    if (!m->main)
        switch (more) {
        case 1 << 4: return 0x010d;
        case 1 << 3: return 0x0106;
        case 1 << 2: return 0x0111;
        case 1 << 1: return 0x0105;
        case 1: return 0x0112;
        }
    return 0x1000 | m->main << 5 | more;
}

static const char *product_name(const struct mode *m)
{
    static const char *const mains[] = { NULL, "TB-X605F keyboard and mouse", "TB-X605F graphics tablet",
                                         "TB-X605F gamepad", "TB-X605F gamepad", "TB-X605F guitar", "TB-X605F MIDI" };

    /* Each part has its own name then. A PC with Linux shows only 31 characters of both */
    if (!!m->main + !!m->cameras + (m->sound && !m->cameras) + m->drive + m->screen > 1)
        return "TB-X605F";
    if (m->main)
        return m->kind == 7 ? "TB-X605F guitar" : mains[m->main];
    return m->cameras ? "TB-X605F webcam" : m->sound ? "TB-X605F sound" : m->screen ? "TB-X605F screen" :
           m->cdrom ? "TB-X605F CD drive" : "TB-X605F USB drive";
}

static int add_main(const struct mode *m)
{
    switch (m->main) {
    case NONE:
        break;
    case HID:
        if (add_keyboard_and_mouse())
            return -1;
        if (add_touchpad()) {
            LOG("no touchpad, only a mouse: %s", strerror(errno));
            remove_touchpad();
        }
        break;
    case TABLET:
        /* The PC must see a graphics tablet and nothing else that points. The keyboard is for the shortcuts, like the
         * keys next to the surface of such a tablet */
        return add_hid(2, 0, sizeof(struct pen), pen_desc, sizeof(pen_desc)) ||
               add_hid(0, 1, 8, keyboard_desc, sizeof(keyboard_desc)) ? -1 : 0;
    case XBOX_PAD:
        return add_xbox(m->kind);
    case PAD:
    case GUITAR:
        return add_hid(3, 0, sizeof(struct gamepad), gamepad_desc, sizeof(gamepad_desc));
    case MIDI:
        /* The keyboard is for the programs that know shortcuts and no MIDI */
        return add_midi() || add_keyboard_and_mouse() ? -1 : 0;
    }
    return 0;
}

static int open_main(const struct mode *m)
{
    if (m->main == HID || m->main == TABLET || m->main == MIDI)
        keyboard = open_hid(0);
    if (m->main == HID || m->main == MIDI)
        mouse = open_hid(1);
    if (m->main == TABLET)
        pen = open_hid(2);
    if (m->main == PAD || m->main == GUITAR)
        gamepad = open_hid(3);
    switch (m->main) {
    case HID: return keyboard < 0 || mouse < 0 ? -1 : 0;
    case TABLET: return keyboard < 0 || pen < 0 ? -1 : 0;
    case PAD:
    case GUITAR: return gamepad < 0 ? -1 : 0;
    case MIDI: return keyboard < 0 || mouse < 0 ? -1 : open_midi();
    default: return 0;
    }
}

enum { NO_ROOM, BAD_MAIN, BAD_SOUND, BAD_DRIVE, BAD_SCREEN };

static int add_all(const struct mode *m)
{
    /* "Several interfaces for one function": Windows needs it for the webcams, the sound and the network */
    const int class = m->cameras || m->sound || m->screen ? 0xef : 0;
    int i;

    if (make_gadget(product_number(m), class, product_name(m)))
        return BAD_MAIN;
    /* The webcams first: video_setup() knows their two interfaces by an even and an odd number */
    for (i = 0; i < m->cameras; i++)
        if (add_camera(i, m->cameras))
            return NO_ROOM;
    /* Before the MIDI port: Linux looks for the parts of the sound in the first audio function */
    if (m->sound && add_sound())
        return BAD_SOUND;
    if (add_main(m))
        return BAD_MAIN;
    /* The tablet is the speakers of the PC: it can also pause what they play */
    if (m->sound && add_hid(4, 0, 2, media_desc, sizeof(media_desc)))
        return BAD_SOUND;
    if (m->drive && add_drive(m->file, m->cdrom, m->writable))
        return BAD_DRIVE;
    if (m->screen && add_network())
        return BAD_SCREEN;
    return -1;
}

/* Takes away what stands in the way. When the USB controller has no room for all of it, the sound goes first, then the
 * second webcam, then the other, then what else came beside the mode. Answers 0 when nothing is left to try */
static int try_less(struct mode *m, struct mode *wanted, int problem)
{
    if (problem == BAD_SOUND)
        m->sound = wanted->sound = 0;
    else if (problem == BAD_DRIVE)
        m->drive = 0;
    else if (problem == BAD_SCREEN)
        m->screen = 0;
    else if (problem == NO_ROOM && m->sound && (m->main || m->cameras || m->drive || m->screen))
        m->sound = 0;
    else if (problem == NO_ROOM && m->cameras)
        m->cameras--, m->sound = wanted->sound;
    else if (problem == NO_ROOM && m->drive && m->type != 'D')
        m->drive = wanted->drive = 0, m->sound = wanted->sound;
    else if (problem == NO_ROOM && m->screen && m->type != 'W')
        m->screen = wanted->screen = 0, m->sound = wanted->sound;
    else if (m->main == XBOX_PAD) {
        LOG("no controller for Xbox, only a common one");
        m->main = m->kind == 7 ? GUITAR : PAD;
        m->cameras = wanted->cameras;
        m->sound = wanted->sound;
        m->drive = wanted->drive;
        m->screen = wanted->screen;
    } else
        return 0;
    return m->main || m->cameras || m->sound || m->drive || m->screen;
}

static int start(char type, const uint8_t *data, int file)
{
    const char *const type_names = "HBJYVDW";
    const int more = type == 'V' ? (beside & ~7) | (data[0] & 7) : beside;
    struct mode m = {
        .cameras = more & WEBCAMS ? more & ONE_WEBCAM ? 1 : CAMERAS : 0,
        .sound = more & SOUND ? 1 : 0, .drive = more & DRIVE ? 1 : 0, .screen = more & SCREEN || type == 'W',
        .file = beside_file, .cdrom = more & CD ? 1 : 0, .writable = more & WRITABLE ? 1 : 0,
        .type = type,
    }, wanted;

    if (!strchr(type_names, type))
        return -1;
    if (type == 'H')
        m.main = HID;
    if (type == 'B')
        m.main = TABLET;
    if (type == 'Y')
        m.main = MIDI;
    if (type == 'J') {
        m.kind = data[0];
        m.main = data[1] ? XBOX_PAD : m.kind == 7 ? GUITAR : PAD;
        memset(&pad, 0, sizeof(pad));
        pad.size = sizeof(pad);
    }
    if (type == 'D') {
        m.drive = 1;
        m.file = file;
        m.cdrom = data[0];
        m.writable = data[1];
    }
    if (m.drive && m.file < 0) {
        errno = EBADF;
        if (type == 'D')
            return -1;
        m.drive = 0;
    }
    wanted = m;
    for (;;) {
        int problem = add_all(&m), error;

        if (problem < 0 && !bind_gadget())
            break;
        error = errno;
        LOG("%d webcams, sound %d, drive %d, screen %d: %s", m.cameras, m.sound, m.drive, m.screen, strerror(error));
        if (!try_less(&m, &wanted, problem < 0 ? NO_ROOM : problem)) {
            errno = error;
            return -1;
        }
    }
    stop_adb(beside & KEEP_ADB);
    if (open_main(&m)) {
        LOG("the keyboard, the controller or the MIDI port did not open: %s", strerror(errno));
        return -1;
    }
    if (open_cameras(m.cameras)) {
        LOG("the webcams did not open: %s", strerror(errno));
        return -1;
    }
    if (m.sound && start_sound() && !m.main && !m.cameras && !m.drive && !m.screen)
        return -1;
    if (m.sound)
        media = open_hid(4);
    if (m.screen && open_network()) {
        LOG("network: %s", strerror(errno));
        if (type == 'W')
            return -1;
        close(network);
        network = -1;
    }
    has_drive = m.drive;
    running = 1;
    if (type == 'J') {
        const uint8_t is_xbox = m.main == XBOX_PAD;

        reply('X', &is_xbox, 1);
    }
    return 0;
}

/* Whether the PC uses the tablet: -1 before the app knows it */
static int configured = -1;

/* Leaves the port free, for the next mode or for Android */
static void close_mode(void)
{
    static const uint8_t none[8];
    static const struct pen away = { .number = PEN };
    static const uint8_t still[offsetof(struct xbox, end) - offsetof(struct xbox, buttons)];
    int i;

    stop_sound();
    if (gamepad >= 0 || xbox >= 0) {
        pad_state(still);
        usleep(30000);
        if (gamepad >= 0)
            close(gamepad);
    }
    if (midi >= 0) {
        /* No note stays either */
        for (i = 0; i < 16; i++)
            (void)!write(midi, (const uint8_t[]){ 0xb0 | i, 123, 0 }, 3);
        usleep(30000);
        close(midi);
    }
    if (keyboard >= 0) {
        /* No key stays down on the PC */
        (void)!write(keyboard, none, 8);
        (void)!write(mouse, none, 5);
        (void)!write(pen, &away, sizeof(away));
        if (last_place.buttons) {
            /* Where it is: another place would move the pointer */
            last_place.buttons = last_place.wheel = last_place.sideways = 0;
            (void)!write(pen, &last_place, sizeof(last_place));
        }
        usleep(30000);
        close(keyboard);
    }
    if (media >= 0) {
        (void)!write(media, none, 2);
        usleep(30000);
        close(media);
    }
    if (mouse >= 0)
        close(mouse);
    if (pen >= 0)
        close(pen);
    for (i = 0; i < CAMERAS; i++) {
        if (cameras[i].video >= 0) {
            video_off(&cameras[i]);
            close(cameras[i].video);
        }
        cameras[i].video = -1;
    }
    if (network >= 0)
        close(network);
    forget_late_reports();
    keyboard = mouse = pen = gamepad = midi = media = network = -1;
    has_drive = running = 0;
    configured = -1;
    remove_gadget();
}

static void stop(void)
{
    close_mode();
    give_port_back();
}

static void forget_beside(void)
{
    if (beside_file >= 0)
        close(beside_file);
    beside_file = -1;
    beside = 0;
}

/* ---- main loop ---- */

/* The state that a PC which takes nothing, asleep for example, gets when it wakes up */
static struct { int fd, error; size_t size; uint8_t data[16]; } late[REPORTS];

/* The pen and the mouse of a graphics tablet share a file */
static int is_late(int fd)
{
    int i;

    for (i = 0; i < REPORTS; i++)
        if (late[i].size && late[i].fd == fd)
            return 1;
    return 0;
}

static void send_report(int which, int fd, const uint8_t *data, size_t size)
{
    /* Longer than a busy PC needs, so that no key gets lost. A PC that sleeps costs this only once */
    const int64_t end = now_ms() + 1000;

    if (fd < 0 || size > sizeof(late->data))
        return;
    /* EAGAIN: the PC did not take the last one yet. A lost key release would repeat the key for ever */
    while (!is_late(fd)) {
        struct pollfd p = { fd, POLLOUT, 0 };

        if (write(fd, data, size) >= 0) {
            late[which].error = 0;
            return;
        }
        if (errno != EAGAIN) {
            /* No PC. Said once, not for each move */
            if (late[which].error != errno)
                LOG("key or move lost: %s", strerror(errno));
            late[which].error = errno;
            return;
        }
        if (now_ms() >= end) {
            LOG("the PC takes nothing: only the last state waits for it");
            break;
        }
        poll(&p, 1, 20);
    }
    late[which].fd = fd;
    late[which].size = size;
    memcpy(late[which].data, data, size);
    /* The buttons of the mouse are a state, its moves are not */
    if (which == MOUSE)
        memset(late[which].data + 1, 0, size - 1);
    /* Neither are the turns of a wheel */
    if (which == PLACE)
        memset(late[which].data + offsetof(struct place, wheel), 0, size - offsetof(struct place, wheel));
}

static void forget_late_reports(void)
{
    memset(late, 0, sizeof(late));
}

static void send_late_report(int which)
{
    if (write(late[which].fd, late[which].data, late[which].size) >= 0 || errno != EAGAIN)
        late[which].size = 0;
}

static int handle_message(void)
{
    uint8_t head[5], data[4096] = { 0 };
    int file = -1, failed = 0;
    size_t size;

    if (receive(head, sizeof(head), &file))
        return -1;
    size = head[1] << 24 | head[2] << 16 | head[3] << 8 | head[4];
    if (size > (head[0] == 'F' ? MAX_FRAME : sizeof(data)) ||
        receive(head[0] == 'F' ? frame : data, size, &file)) {
        if (file >= 0)
            close(file);
        return -1;
    }
    switch (head[0]) {
    case 'K':
        send_report(KEYBOARD, keyboard, data, 8);
        break;
    case 'M':
        send_report(MOUSE, mouse, data, 5);
        break;
    case 'G':
        memmove(data + 1, data, sizeof(struct pen) - 1);
        data[0] = PEN;
        send_report(OTHER, pen, data, sizeof(struct pen));
        break;
    case 'Z':
        memmove(data + 1, data, sizeof(struct place) - 1);
        data[0] = POINTER;
        memcpy(&last_place, data, sizeof(last_place));
        send_report(PLACE, pen, data, sizeof(struct place));
        break;
    case 'C':
        /* Pressed, then let go */
        send_report(MEDIA, media, data, 2);
        memset(data, 0, 2);
        send_report(MEDIA, media, data, 2);
        break;
    case 'P':
        touchpad_fingers(data);
        break;
    case 'F':
        if (size && frame[0] < CAMERAS)
            video_frame(&cameras[frame[0]], frame + 1, size - 1);
        break;
    case 'A':
        sound_heard(data, size / 2);
        break;
    case 'X':
        pad_state(data);
        break;
    case 'I':
        /* A full buffer: the PC does not listen */
        if (midi >= 0 && write(midi, data, size) < 0 && errno != EAGAIN)
            LOG("midi: %s", strerror(errno));
        break;
    case 'N':
        forget_beside();
        beside = data[0];
        beside_file = file;
        file = -1;
        break;
    case 'H':
    case 'B':
    case 'D':
    case 'V':
    case 'J':
    case 'Y':
    case 'W':
        close_mode();
        failed = start(head[0], data, file);
        forget_beside();
        if (failed) {
            int error = errno;

            stop();
            reply_error(strerror(error));
        } else {
            const uint8_t started[] = { (cameras[0].video >= 0) + (cameras[1].video >= 0), sound.running,
                                        has_drive, network >= 0 };

            reply('O', started, sizeof(started));
        }
        failed = 0;
        break;
    default:
        failed = -1;
    }
    if (file >= 0)
        close(file);
    return failed;
}

static void serve(void)
{
    char path[192], state[32];
    int lights = -1;
    int64_t next = 0;

    for (;;) {
        struct pollfd p[] = { { client, POLLIN, 0 }, { keyboard, POLLIN, 0 }, { touchpad, POLLIN, 0 },
                              { xbox, POLLIN, 0 }, { midi, POLLIN, 0 },
                              { cameras[0].video, POLLPRI, 0 }, { cameras[1].video, POLLPRI, 0 },
                              { late[0].size ? late[0].fd : -1, POLLOUT, 0 },
                              { late[1].size ? late[1].fd : -1, POLLOUT, 0 },
                              { late[2].size ? late[2].fd : -1, POLLOUT, 0 },
                              { late[3].size ? late[3].fd : -1, POLLOUT, 0 },
                              { late[4].size ? late[4].fd : -1, POLLOUT, 0 }, { network, POLLIN, 0 } };
        int i;

        if (poll(p, ARRAY_SIZE(p), 500) < 0 && errno != EINTR)
            return;
        if (p[1].revents & POLLIN) {
            uint8_t report[8];

            if (read(keyboard, report, sizeof(report)) > 0 && report[0] != lights) {
                lights = report[0];
                reply('L', report, 1);
            }
        }
        if (p[2].revents & POLLIN)
            touchpad_events();
        if (p[3].revents & POLLIN)
            xbox_events();
        if (p[4].revents & POLLIN) {
            uint8_t data[240];
            ssize_t n = read(midi, data, sizeof(data));

            if (n > 0)
                reply('I', data, n);
        }
        if (p[5].revents & POLLPRI)
            video_events(&cameras[0]);
        if (p[6].revents & POLLPRI)
            video_events(&cameras[1]);
        for (i = 0; i < REPORTS; i++)
            if (p[7 + i].revents)
                send_late_report(i);
        if (p[7 + REPORTS].revents & POLLIN)
            network_events();
        if (p[0].revents && handle_message())
            return;
        if (now_ms() < next || !running)
            continue;
        next = now_ms() + 500;
        snprintf(path, sizeof(path), "/sys/class/udc/%s/state", udc);
        read_line(path, state, sizeof(state));
        if (configured != !strcmp(state, "configured")) {
            uint8_t value = configured = !strcmp(state, "configured");

            reply('S', &value, 1);
        }
    }
}

static int get_socket(int argc, char **argv)
{
#ifdef __ANDROID__
    (void)argc;
    (void)argv;
    return android_get_control_socket("x605f_usbd");
#else
    struct sockaddr_un address = { .sun_family = AF_UNIX };
    int fd = socket(AF_UNIX, SOCK_STREAM | SOCK_CLOEXEC, 0);

    if (argc < 2)
        return -1;
    snprintf(address.sun_path, sizeof(address.sun_path), "%s", argv[1]);
    unlink(argv[1]);
    return bind(fd, (struct sockaddr *)&address, sizeof(address)) ? -1 : fd;
#endif
}

int main(int argc, char **argv)
{
    int server = get_socket(argc, argv);

    signal(SIGPIPE, SIG_IGN);
    frame = malloc(MAX_FRAME);
    if (server < 0 || !frame || listen(server, 1)) {
        LOG("no socket: %s", strerror(errno));
        return 1;
    }
    /* Left by a run that did not end well: Android gets its port back */
    if (!access(G "/configs/c.1", F_OK)) {
        find_udc();
        strcpy(android_gadget, "g1");
        adb_waits = port_taken = 1;
        remove_gadget();
        give_port_back();
    }
    for (;;) {
        struct pollfd p = { server, POLLIN, 0 };

        /* Only when init did not do it after the start of ADB */
        if (bind_again && !poll(&p, 1, bind_again > now_ms() ? bind_again - now_ms() : 0)) {
            bind_android();
            bind_again = 0;
        }
        client = accept4(server, NULL, NULL, SOCK_CLOEXEC);
        if (client < 0)
            continue;
        serve();
        stop();
        forget_beside();
        close(client);
        client = -1;
    }
}
