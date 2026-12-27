/*
 * Reads the audio CDs of a USB drive for the X605FCdPlayer app.
 *
 * The app sends one line, then the daemon answers and closes the connection:
 *   T              state of the drive: one of the lines below, then one line per track for A:
 *                  number, first sector, sectors, 1 for sound or 0 for files
 *   P start count  the sound of these sectors, 44100 Hz, 16 bits little endian, stereo. 75 sectors are one second
 *   E              open the drive: O when done, B when the disc is in use, X when the drive refused
 * States:
 *   N no drive   D no disc   W the disc starts   F a disc without sound   A a disc with sound
 */

#define _GNU_SOURCE
#include <errno.h>
#include <fcntl.h>
#include <limits.h>
#include <signal.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/socket.h>
#include <sys/un.h>
#include <unistd.h>

#include <linux/cdrom.h>

#ifdef __ANDROID__
#include <cutils/sockets.h>
#include <log/log.h>
#define LOG(...) ALOG(LOG_INFO, "x605f_cdd", __VA_ARGS__)
#else
#define LOG(...) do { fprintf(stderr, "x605f_cdd: " __VA_ARGS__); fputc('\n', stderr); } while (0)
#endif

#define SECTOR 2352
/* 25 sectors stay under the 120 kB that a USB drive takes at once, and are a third of a second */
#define CHUNK 25
/* Between the sound and the files of a CD with both: end of a session, start of the next one */
#define SESSION_GAP 11400
/* Six seconds of sound wait in the socket, for a scratch or a slow drive */
#define AHEAD (6 * 75 * SECTOR)

static int say(int client, const void *data, size_t size)
{
    const char *p = data;

    while (size) {
        ssize_t n = TEMP_FAILURE_RETRY(write(client, p, size));
        if (n <= 0)
            return -1;
        p += n;
        size -= n;
    }
    return 0;
}

static int open_drive(int flags)
{
    char path[32];

    for (int i = 0; i < 4; i++) {
        snprintf(path, sizeof(path), "/dev/block/sr%d", i);
        /* O_NONBLOCK opens the drive without a disc too, and does not lock its door */
        int fd = open(path, O_RDONLY | O_NONBLOCK | O_CLOEXEC | flags);
        if (fd >= 0)
            return fd;
        if (errno == EBUSY)
            break;
        if (errno != ENOENT && errno != ENXIO)
            LOG("%s: %s", path, strerror(errno));
    }
    return -1;
}

static int track_start(int fd, int track, int *data)
{
    struct cdrom_tocentry e = { .cdte_track = track, .cdte_format = CDROM_LBA };

    if (ioctl(fd, CDROMREADTOCENTRY, &e))
        return -1;
    *data = !!(e.cdte_ctrl & CDROM_DATA_TRACK);
    return e.cdte_addr.lba;
}

static void tell_tracks(int client)
{
    int fd = open_drive(0);
    const char *state = "D\n";
    struct cdrom_tochdr header;
    char text[100 * 32] = "";
    size_t size = 0;
    int sound = 0;

    if (fd < 0) {
        say(client, "N\n", 2);
        return;
    }
    switch (ioctl(fd, CDROM_DRIVE_STATUS, CDSL_CURRENT)) {
    case CDS_DRIVE_NOT_READY:
        state = "W\n";
        break;
    case CDS_NO_INFO:
    case CDS_DISC_OK:
        /* A blank disc has no table of contents */
        if (ioctl(fd, CDROMREADTOCHDR, &header))
            break;
        state = "F\n";
        for (int t = header.cdth_trk0; t <= header.cdth_trk1 && t < 100; t++) {
            int data, next_data = 0;
            int start = track_start(fd, t, &data);
            int end = track_start(fd, t < header.cdth_trk1 ? t + 1 : CDROM_LEADOUT, &next_data);
            if (start < 0 || end <= start)
                continue;
            if (!data && t < header.cdth_trk1 && next_data && end - start > SESSION_GAP)
                end -= SESSION_GAP;
            sound |= !data;
            size += snprintf(text + size, sizeof(text) - size, "%d %d %d %d\n", t, start, end - start, !data);
        }
        if (sound)
            state = "A\n";
        break;
    }
    close(fd);
    if (!say(client, state, 2) && sound)
        say(client, text, size);
}

static int read_sound(int fd, void *buffer, int start, int count)
{
    struct cdrom_read_audio r = { .addr = { .lba = start }, .addr_format = CDROM_LBA, .nframes = count, .buf = buffer };

    return ioctl(fd, CDROMREADAUDIO, &r) ? -errno : 0;
}

static void play(int client, int start, int count)
{
    static uint8_t buffer[CHUNK * SECTOR];
    int fd = open_drive(0), ahead = AHEAD, lost = 0;

    if (fd < 0)
        return;
    setsockopt(client, SOL_SOCKET, SO_SNDBUFFORCE, &ahead, sizeof(ahead));
    /* Slow enough to be quiet, fast enough to stay ahead. Many drives ignore it */
    ioctl(fd, CDROM_SELECT_SPEED, 8);

    while (count > 0) {
        int n = count < CHUNK ? count : CHUNK;

        if (read_sound(fd, buffer, start, n)) {
            /* A scratch: read what is around it, and be silent on it */
            for (int i = 0; i < n; i++) {
                uint8_t *sector = buffer + i * SECTOR;
                int err = read_sound(fd, sector, start + i, 1);
                if (err)
                    err = read_sound(fd, sector, start + i, 1);
                if (!err)
                    continue;
                if (ioctl(fd, CDROM_DRIVE_STATUS, CDSL_CURRENT) != CDS_DISC_OK) {
                    LOG("the disc is gone: %s", strerror(-err));
                    close(fd);
                    return;
                }
                memset(sector, 0, SECTOR);
                if (++lost == 1)
                    LOG("sector %d is not readable: %s", start + i, strerror(-err));
            }
        }
        if (say(client, buffer, n * SECTOR))
            break;
        start += n;
        count -= n;
    }
    if (lost)
        LOG("%d sectors were not readable", lost);
    close(fd);
}

static void eject(int client)
{
    int fd = open_drive(O_EXCL), err = errno;

    /* Android keeps a disc with files for itself: O_EXCL refuses it. The kernel does not check by itself */
    if (fd >= 0) {
        err = ioctl(fd, CDROMEJECT) ? errno : 0;
        close(fd);
    }
    if (err)
        LOG("eject: %s", strerror(err));
    say(client, !err ? "O\n" : err == EBUSY ? "B\n" : "X\n", 2);
}

static void serve(int client)
{
    char line[64];
    size_t size = 0;
    int start, count;

    while (size < sizeof(line) - 1) {
        if (TEMP_FAILURE_RETRY(read(client, line + size, 1)) != 1)
            return;
        if (line[size++] == '\n')
            break;
    }
    line[size] = 0;

    if (line[0] == 'T')
        tell_tracks(client);
    else if (line[0] == 'E')
        eject(client);
    else if (sscanf(line, "P %d %d", &start, &count) == 2 && start >= 0 && count > 0)
        play(client, start, count);
}

int main(int argc, char **argv)
{
    int listener;

    signal(SIGPIPE, SIG_IGN);
    signal(SIGCHLD, SIG_IGN);

#ifdef __ANDROID__
    (void)argc;
    (void)argv;
    listener = android_get_control_socket("x605f_cdd");
#else
    struct sockaddr_un a = { .sun_family = AF_UNIX };
    if (argc < 2)
        return 1;
    snprintf(a.sun_path, sizeof(a.sun_path), "%s", argv[1]);
    unlink(a.sun_path);
    listener = socket(AF_UNIX, SOCK_STREAM, 0);
    if (bind(listener, (struct sockaddr *)&a, sizeof(a)))
        return 1;
#endif
    if (listener < 0 || listen(listener, 4)) {
        LOG("socket: %s", strerror(errno));
        return 1;
    }

    for (;;) {
        int client = accept4(listener, NULL, NULL, SOCK_CLOEXEC);
        if (client < 0) {
            if (errno != EINTR)
                sleep(1);
            continue;
        }
        /* One process for each request: the app asks for the tracks while the sound plays */
        if (!fork()) {
            close(listener);
            serve(client);
            _exit(0);
        }
        close(client);
    }
}
