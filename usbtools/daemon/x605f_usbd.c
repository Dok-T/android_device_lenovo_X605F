/*
 * Turns the USB port of the tablet into a keyboard and a mouse, a drive or a webcam for a PC.
 *
 * The X605FUsbTools app connects to the socket and asks for one of them. The daemon then unbinds the
 * USB gadget of Android, binds its own, and gives the port back to Android when the app disconnects.
 *
 * Every message is one byte for the type, the size of the data in 4 bytes (big endian), then the data.
 *
 * From the app:
 *   H                  start the keyboard and the mouse
 *   K 8 bytes          state of the keyboard, as in the boot protocol of USB HID
 *   M 4 bytes          buttons, x, y and wheel of the mouse
 *   D 2 bytes + file   start the drive: 1 for a CD drive, 1 to let the PC write. The file comes with SCM_RIGHTS
 *   V                  start the webcam
 *   F jpeg             one picture of the webcam
 * To the app:
 *   O                  started
 *   E text             it did not start
 *   S 1 byte           1 when the PC uses the tablet, 0 when it does not
 *   L 1 byte           lights of the keyboard: 1 num lock, 2 caps lock, 4 scroll lock
 *   R 6 bytes          the PC opens the webcam: width, height, pictures per second. All 0 when it closes it
 */

#define _GNU_SOURCE
#include <dirent.h>
#include <errno.h>
#include <fcntl.h>
#include <poll.h>
#include <signal.h>
#include <stdarg.h>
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

#include <linux/usb/ch9.h>
#include <linux/videodev2.h>

#ifdef __ANDROID__
#include <cutils/sockets.h>
#include <log/log.h>
#define LOG(...) ALOG(LOG_INFO, "x605f_usbd", __VA_ARGS__)
#else
#define LOG(...) do { fprintf(stderr, "x605f_usbd: " __VA_ARGS__); fputc('\n', stderr); } while (0)
#endif

#define GADGETS "/config/usb_gadget"
#define NAME "x605f"
#define G GADGETS "/" NAME
#define UVC G "/functions/uvc.0"
#define MAX_FRAME (1024 * 1024)
#define ARRAY_SIZE(a) (sizeof(a) / sizeof((a)[0]))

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
    0x15, 0x81, 0x25, 0x7f, 0x75, 0x08, 0x95, 0x03, 0x81, 0x06, 0xc0, 0xc0,
};

static const struct { uint16_t width, height; uint32_t max_size; } sizes[] = {
    { 1280, 720, 1280 * 720 }, { 640, 480, 640 * 480 },
};
/* 30, 20 and 10 pictures per second, in units of 100 ns */
static const uint32_t intervals[] = { 333333, 500000, 1000000 };

static int client = -1;
static int keyboard = -1, mouse = -1, video = -1;
static char udc[128], android_gadget[64];
static struct uvc_control probe, commit;
static int uvc_selector, uvc_streaming;
static struct { void *start; size_t length; } buffers[4];
static unsigned buffer_count, buffer_used;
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

/* ---- webcam ---- */

static void video_off(void)
{
    enum v4l2_buf_type type = V4L2_BUF_TYPE_VIDEO_OUTPUT;
    struct v4l2_requestbuffers request = { .type = type, .memory = V4L2_MEMORY_MMAP };
    static const uint8_t closed[6];
    unsigned i;

    if (!uvc_streaming)
        return;
    uvc_streaming = 0;
    ioctl(video, VIDIOC_STREAMOFF, &type);
    for (i = 0; i < buffer_count; i++)
        munmap(buffers[i].start, buffers[i].length);
    buffer_count = 0;
    ioctl(video, VIDIOC_REQBUFS, &request);
    reply('R', closed, sizeof(closed));
}

static void video_on(void)
{
    enum v4l2_buf_type type = V4L2_BUF_TYPE_VIDEO_OUTPUT;
    struct v4l2_requestbuffers request = { .count = ARRAY_SIZE(buffers), .type = type,
                                           .memory = V4L2_MEMORY_MMAP };
    const int size = commit.frame - 1;
    struct v4l2_format format = { .type = type };
    uint8_t opened[6];

    video_off();
    format.fmt.pix.width = sizes[size].width;
    format.fmt.pix.height = sizes[size].height;
    format.fmt.pix.pixelformat = V4L2_PIX_FMT_MJPEG;
    format.fmt.pix.sizeimage = sizes[size].max_size;
    /* The kernel answers VIDIOC_REQBUFS with the number of buffers */
    if (ioctl(video, VIDIOC_S_FMT, &format) < 0 || ioctl(video, VIDIOC_REQBUFS, &request) < 0) {
        LOG("webcam buffers: %s", strerror(errno));
        return;
    }
    for (buffer_count = 0; buffer_count < request.count; buffer_count++) {
        struct v4l2_buffer b = { .index = buffer_count, .type = type, .memory = V4L2_MEMORY_MMAP };
        void *start = MAP_FAILED;

        if (!ioctl(video, VIDIOC_QUERYBUF, &b))
            start = mmap(NULL, b.length, PROT_READ | PROT_WRITE, MAP_SHARED, video, b.m.offset);
        if (start == MAP_FAILED) {
            LOG("webcam buffer %u: %s", buffer_count, strerror(errno));
            break;
        }
        buffers[buffer_count].start = start;
        buffers[buffer_count].length = b.length;
    }
    buffer_used = 0;
    uvc_streaming = 1;
    if (!buffer_count || ioctl(video, VIDIOC_STREAMON, &type)) {
        LOG("webcam start: %s", strerror(errno));
        video_off();
        return;
    }
    LOG("webcam %ux%u, %u pictures per second", sizes[size].width, sizes[size].height,
        10000000 / commit.interval);
    put16(opened, sizes[size].width);
    put16(opened + 2, sizes[size].height);
    put16(opened + 4, 10000000 / commit.interval);
    reply('R', opened, sizeof(opened));
}

/* A picture that comes while all the buffers wait for the PC is lost, the next one is newer anyway */
static void video_frame(size_t size)
{
    struct v4l2_buffer b = { .type = V4L2_BUF_TYPE_VIDEO_OUTPUT, .memory = V4L2_MEMORY_MMAP };

    if (!uvc_streaming || !size || size > buffers[0].length)
        return;
    if (buffer_used < buffer_count)
        b.index = buffer_used;
    else if (ioctl(video, VIDIOC_DQBUF, &b))
        return;
    memcpy(buffers[b.index].start, frame, size);
    b = (struct v4l2_buffer){ .index = b.index, .type = V4L2_BUF_TYPE_VIDEO_OUTPUT,
                              .memory = V4L2_MEMORY_MMAP, .bytesused = size, .field = V4L2_FIELD_NONE };
    if (ioctl(video, VIDIOC_QBUF, &b))
        LOG("webcam picture: %s", strerror(errno));
    else if (buffer_used < buffer_count)
        buffer_used++;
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

static void video_setup(const struct usb_ctrlrequest *req)
{
    struct uvc_request_data answer = { .length = -1 };
    const int selector = req->wValue >> 8;

    uvc_selector = 0;
    if ((req->bRequestType & (USB_TYPE_MASK | USB_RECIP_MASK)) != (USB_TYPE_CLASS | USB_RECIP_INTERFACE)) {
        /* refused */
    } else if ((req->wIndex & 0xff) == 0) {
        answer.length = camera_control(req, answer.data);
    } else if (selector == 1 || selector == 2) {    /* probe or commit */
        answer.length = sizeof(probe);
        switch (req->bRequest) {
        case 0x01:                                  /* SET_CUR */
            uvc_selector = selector;
            break;
        case 0x81:                                  /* GET_CUR */
            memcpy(answer.data, selector == 1 ? &probe : &commit, sizeof(probe));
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
            answer.data[0] = sizeof(probe);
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
    if (ioctl(video, UVCIOC_SEND_RESPONSE, &answer))
        LOG("webcam answer: %s", strerror(errno));
}

static void video_data(const struct uvc_request_data *data)
{
    struct uvc_control asked;

    if (!uvc_selector || data->length < 8)
        return;
    memset(&asked, 0, sizeof(asked));
    memcpy(&asked, data->data, sizeof(asked));
    fill_control(uvc_selector == 1 ? &probe : &commit, asked.frame, asked.interval);
    uvc_selector = 0;
}

static void video_events(void)
{
    struct v4l2_event event;

    while (video >= 0 && !ioctl(video, VIDIOC_DQEVENT, &event)) {
        switch (event.type) {
        case UVC_EVENT_SETUP: {
            struct usb_ctrlrequest req;

            memcpy(&req, event.u.data, sizeof(req));
            video_setup(&req);
            break;
        }
        case UVC_EVENT_DATA: {
            struct uvc_request_data data;

            memcpy(&data, event.u.data, sizeof(data));
            video_data(&data);
            break;
        }
        case UVC_EVENT_STREAMON:
            video_on();
            break;
        case UVC_EVENT_STREAMOFF:
        case UVC_EVENT_DISCONNECT:
            video_off();
            break;
        }
    }
}

/* ---- gadget ---- */

/* Removes what is in the gadget, in the order that the kernel wants */
static void remove_gadget(void)
{
    static const char *const links[] = {
        G "/configs/c.1/hid.0", G "/configs/c.1/hid.1", G "/configs/c.1/mass_storage.0", G "/configs/c.1/uvc.0",
        UVC "/control/class/fs/h", UVC "/control/class/ss/h",
        UVC "/streaming/class/fs/h", UVC "/streaming/class/hs/h", UVC "/streaming/class/ss/h",
        UVC "/streaming/header/h/m",
    };
    static const char *const dirs[] = {
        UVC "/streaming/header/h", UVC "/streaming/mjpeg/m/f1", UVC "/streaming/mjpeg/m/f2",
        UVC "/streaming/mjpeg/m", UVC "/control/header/h",
        G "/functions/hid.0", G "/functions/hid.1", G "/functions/mass_storage.0", UVC,
        G "/configs/c.1/strings/0x409", G "/configs/c.1", G "/strings/0x409", G,
    };
    unsigned i;

    if (access(G, F_OK))
        return;
    set(G "/UDC", "none\n");
    for (i = 0; i < ARRAY_SIZE(links); i++)
        unlink(links[i]);
    for (i = 0; i < ARRAY_SIZE(dirs); i++)
        if (rmdir(dirs[i]) && errno != ENOENT)
            LOG("rmdir %s: %s", dirs[i], strerror(errno));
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
        set(path, "none\n");
    }
    if (d)
        closedir(d);
}

static void give_port_back(void)
{
    char path[128], value[sizeof(udc)];

    if (!android_gadget[0])
        return;
    snprintf(path, sizeof(path), GADGETS "/%s/UDC", android_gadget);
    read_line(path, value, sizeof(value));
    /* Android may have configured it again in the meantime. Then the port was busy, and it is not bound */
    if (!value[0])
        set(path, "%s\n", udc);
    android_gadget[0] = 0;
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
    return set(HID("protocol"), "%d\n", protocol) || set(HID("subclass"), "1\n") ||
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
            usleep(50000);
    }
    if (fd < 0)
        LOG("%s: %s", path, strerror(errno));
    return fd;
}

static int start_hid(void)
{
    if (make_gadget(0x0104, 0, "TB-X605F keyboard and mouse") ||
        add_hid(0, 1, 8, keyboard_desc, sizeof(keyboard_desc)) ||
        add_hid(1, 2, 4, mouse_desc, sizeof(mouse_desc)) || bind_gadget())
        return -1;
    keyboard = open_hid(0);
    mouse = open_hid(1);
    return keyboard < 0 || mouse < 0 ? -1 : 0;
}

static int start_drive(int file, int cdrom, int writable)
{
    const char *lun = G "/functions/mass_storage.0/lun.0/";
    char path[128], name[32];
#define LUN(name) (snprintf(path, sizeof(path), "%s" name, lun), path)

    snprintf(name, sizeof(name), "/proc/self/fd/%d", file);
    if (make_gadget(0x0105, 0, cdrom ? "TB-X605F CD drive" : "TB-X605F USB drive") ||
        make_dir(G "/functions/mass_storage.0") || set(G "/functions/mass_storage.0/stall", "0\n") ||
        set(LUN("cdrom"), "%d\n", cdrom) || set(LUN("ro"), "%d\n", cdrom || !writable) ||
        set(LUN("removable"), "1\n") || set(LUN("file"), "%s\n", name) ||
        make_link(G "/functions/mass_storage.0", G "/configs/c.1/mass_storage.0"))
        return -1;
    return bind_gadget();
}

static int add_frame_size(int index)
{
    char dir[80], path[112];
    const unsigned width = sizes[index].width, height = sizes[index].height;

    snprintf(dir, sizeof(dir), UVC "/streaming/mjpeg/m/f%d", index + 1);
#define SIZE(name) (snprintf(path, sizeof(path), "%s/" name, dir), path)
    return make_dir(dir) || set(SIZE("wWidth"), "%u\n", width) || set(SIZE("wHeight"), "%u\n", height) ||
           set(SIZE("dwMinBitRate"), "%u\n", width * height * 8) ||
           set(SIZE("dwMaxBitRate"), "%u\n", width * height * 60) ||
           set(SIZE("dwMaxVideoFrameBufferSize"), "%u\n", sizes[index].max_size) ||
           set(SIZE("dwDefaultFrameInterval"), "%u\n", intervals[0]) ||
           set(SIZE("dwFrameInterval"), "%u\n%u\n%u\n", intervals[0], intervals[1], intervals[2]) ? -1 : 0;
}

/* One bit for each /dev/video*. The camera of the tablet has some of them */
static uint64_t video_devices(void)
{
    DIR *d = opendir("/dev");
    struct dirent *e;
    uint64_t found = 0;
    unsigned n;

    while (d && (e = readdir(d)))
        if (sscanf(e->d_name, "video%u", &n) == 1 && n < 64)
            found |= 1ULL << n;
    if (d)
        closedir(d);
    return found;
}

static int start_webcam(void)
{
    struct v4l2_event_subscription sub = { 0 };
    uint64_t before, added = 0;
    char path[32];
    unsigned i;

    /* The class of the device is "several interfaces for one function", which Windows needs here */
    if (make_gadget(0x0106, 0xef, "TB-X605F webcam") || make_dir(UVC) ||
        set(UVC "/streaming_maxpacket", "1024\n") ||
        make_dir(UVC "/control/header/h") ||
        /* 1.0: the kernel says 1.5, where the PC wants more than struct uvc_control */
        set(UVC "/control/header/h/bcdUVC", "0x0100\n") ||
        make_link(UVC "/control/header/h", UVC "/control/class/fs/h") ||
        make_link(UVC "/control/header/h", UVC "/control/class/ss/h") ||
        make_dir(UVC "/streaming/mjpeg/m") || add_frame_size(0) || add_frame_size(1) ||
        make_dir(UVC "/streaming/header/h") ||
        make_link(UVC "/streaming/mjpeg/m", UVC "/streaming/header/h/m") ||
        make_link(UVC "/streaming/header/h", UVC "/streaming/class/fs/h") ||
        make_link(UVC "/streaming/header/h", UVC "/streaming/class/hs/h") ||
        make_link(UVC "/streaming/header/h", UVC "/streaming/class/ss/h") ||
        make_link(UVC, G "/configs/c.1/uvc.0"))
        return -1;
    before = video_devices();
    if (bind_gadget())
        return -1;
    for (i = 0; i < 60 && !added; i++) {
        added = video_devices() & ~before;
        if (!added)
            usleep(50000);
    }
    if (!added)
        return -1;
    snprintf(path, sizeof(path), "/dev/video%d", __builtin_ctzll(added));
    for (i = 0; i < 60 && video < 0; i++) {
        video = open(path, O_RDWR | O_NONBLOCK | O_CLOEXEC);
        if (video < 0)
            usleep(50000);
    }
    if (video < 0) {
        LOG("%s: %s", path, strerror(errno));
        return -1;
    }
    fill_control(&probe, 1, intervals[0]);
    commit = probe;
    for (sub.type = UVC_EVENT_CONNECT; sub.type <= UVC_EVENT_DATA; sub.type++)
        if (ioctl(video, VIDIOC_SUBSCRIBE_EVENT, &sub))
            return -1;
    return 0;
}

static void stop(void)
{
    static const uint8_t none[8];

    if (keyboard >= 0) {
        /* No key stays down on the PC */
        (void)!write(keyboard, none, 8);
        (void)!write(mouse, none, 4);
        usleep(30000);
        close(keyboard);
    }
    if (mouse >= 0)
        close(mouse);
    if (video >= 0) {
        video_off();
        close(video);
    }
    keyboard = mouse = video = -1;
    remove_gadget();
    give_port_back();
}

/* ---- main loop ---- */

static void send_report(int fd, const uint8_t *data, size_t size)
{
    int64_t end = now_ms() + 100;

    /* EAGAIN: the PC did not take the last one yet. A lost key release would repeat the key for ever */
    while (fd >= 0 && write(fd, data, size) < 0) {
        struct pollfd p = { fd, POLLOUT, 0 };

        if (errno != EAGAIN || now_ms() >= end) {
            LOG("key or move lost: %s", strerror(errno));
            return;
        }
        poll(&p, 1, 20);
    }
}

static int handle_message(void)
{
    uint8_t head[5], data[8] = { 0 };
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
        send_report(keyboard, data, 8);
        break;
    case 'M':
        send_report(mouse, data, 4);
        break;
    case 'F':
        video_frame(size);
        break;
    case 'H':
    case 'D':
    case 'V':
        stop();
        if (head[0] == 'D' && file < 0)
            failed = 1;
        else
            failed = head[0] == 'H' ? start_hid() : head[0] == 'V' ? start_webcam()
                                                 : start_drive(file, data[0], data[1]);
        if (failed) {
            int error = errno;

            stop();
            reply_error(strerror(error));
        } else {
            reply('O', "", 0);
        }
        break;
    default:
        failed = -1;
    }
    if (file >= 0)
        close(file);
    return failed < 0 && head[0] != 'H' && head[0] != 'D' && head[0] != 'V' ? -1 : 0;
}

static void serve(void)
{
    char path[192], state[32];
    int configured = -1, lights = -1;
    int64_t next = 0;

    for (;;) {
        struct pollfd p[3] = { { client, POLLIN, 0 }, { keyboard, POLLIN, 0 }, { video, POLLPRI, 0 } };

        if (poll(p, 3, 500) < 0 && errno != EINTR)
            return;
        if (p[1].revents & POLLIN) {
            uint8_t report[8];

            if (read(keyboard, report, sizeof(report)) > 0 && report[0] != lights) {
                lights = report[0];
                reply('L', report, 1);
            }
        }
        if (p[2].revents & POLLPRI)
            video_events();
        if (p[0].revents && handle_message())
            return;
        if (now_ms() < next || !udc[0])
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
    if (!access(G, F_OK)) {
        find_udc();
        strcpy(android_gadget, "g1");
        remove_gadget();
        give_port_back();
    }
    for (;;) {
        client = accept4(server, NULL, NULL, SOCK_CLOEXEC);
        if (client < 0)
            continue;
        serve();
        stop();
        close(client);
        client = -1;
        udc[0] = 0;
    }
}
