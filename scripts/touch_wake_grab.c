#include <errno.h>
#include <fcntl.h>
#include <linux/input.h>
#include <poll.h>
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <unistd.h>

static volatile sig_atomic_t g_stop = 0;
static const char *g_bl_node = NULL;
static const char *g_saved_file = NULL;
static int g_max_bl = 0;
static int g_saved_bl = 0;

static void on_signal(int sig) {
    (void)sig;
    g_stop = 1;
}

static int read_int_file(const char *path) {
    int fd = open(path, O_RDONLY);
    if (fd < 0) return -1;
    char buf[32];
    ssize_t n = read(fd, buf, sizeof(buf) - 1);
    close(fd);
    if (n <= 0) return -1;
    buf[n] = '\0';
    return atoi(buf);
}

static void write_int_file(const char *path, int val) {
    int fd = open(path, O_WRONLY | O_CREAT | O_TRUNC, 0644);
    if (fd < 0) return;
    char buf[32];
    int len = snprintf(buf, sizeof(buf), "%d\n", val);
    if (len > 0) {
        (void)write(fd, buf, (size_t)len);
    }
    close(fd);
}

static void write_bl(int val) {
    if (!g_bl_node) return;
    int fd = open(g_bl_node, O_WRONLY);
    if (fd < 0) return;
    char buf[32];
    int len = snprintf(buf, sizeof(buf), "%d\n", val);
    if (len > 0) {
        (void)write(fd, buf, (size_t)len);
    }
    close(fd);
}

static int read_max_bl(const char *bl_node) {
    if (!bl_node) return 0;
    const char *slash = strrchr(bl_node, '/');
    if (!slash) return 0;
    size_t dir_len = (size_t)(slash - bl_node);
    char max_path[256];
    if (dir_len + sizeof("/max_brightness") >= sizeof(max_path)) return 0;
    memcpy(max_path, bl_node, dir_len);
    memcpy(max_path + dir_len, "/max_brightness", sizeof("/max_brightness"));
    int v = read_int_file(max_path);
    return v > 0 ? v : 0;
}

static int fallback_bl(void) {
    if (g_max_bl > 0) {
        int v = (g_max_bl * 35) / 100;
        if (v < 1) v = 1;
        if (v > g_max_bl) v = g_max_bl;
        return v;
    }
    return 128;
}

static int clamp_bl(int val) {
    if (val <= 0) return fallback_bl();
    if (g_max_bl > 0 && val > g_max_bl) return g_max_bl;
    return val;
}

static void save_and_blank(void) {
    int cur = read_int_file(g_bl_node);
    if (cur > 0) {
        g_saved_bl = clamp_bl(cur);
        if (g_saved_file) write_int_file(g_saved_file, g_saved_bl);
    } else if (g_saved_file) {
        int f = read_int_file(g_saved_file);
        if (f > 0) g_saved_bl = clamp_bl(f);
    }
    g_saved_bl = clamp_bl(g_saved_bl);
    write_bl(0);
}

static void restore_bl(void) {
    if (g_saved_bl <= 0 && g_saved_file) {
        int f = read_int_file(g_saved_file);
        if (f > 0) g_saved_bl = f;
    }
    g_saved_bl = clamp_bl(g_saved_bl);
    write_bl(g_saved_bl);
}

static void drain_events(int fd) {
    struct input_event ev[32];
    while (read(fd, ev, sizeof(ev)) > 0) {}
}

int main(int argc, char **argv) {
    if (argc < 5) {
        fprintf(stderr, "Usage: %s <touch_dev> <bl_node> <saved_bl_file> <idle_sec>\n", argv[0]);
        return 1;
    }
    const char *touch_dev = argv[1];
    g_bl_node = argv[2];
    g_saved_file = argv[3];
    g_max_bl = read_max_bl(g_bl_node);
    g_saved_bl = fallback_bl();
    int idle_sec = atoi(argv[4]);
    if (idle_sec < 3) idle_sec = 3;

    signal(SIGINT, on_signal);
    signal(SIGTERM, on_signal);
    signal(SIGHUP, on_signal);

    while (!g_stop) {
        /* 1. BLACK STATE: blank backlight & EVIOCGRAB touchpanel so wake tap is 100% swallowed */
        save_and_blank();
        int fd = open(touch_dev, O_RDONLY | O_NONBLOCK);
        if (fd < 0) {
            usleep(500000);
            continue;
        }
        int grabbed = (ioctl(fd, EVIOCGRAB, (void *)1) == 0);
        drain_events(fd);

        int woke = 0;
        while (!g_stop && !woke) {
            struct pollfd pfd = { .fd = fd, .events = POLLIN };
            int r = poll(&pfd, 1, 2000);
            if (r == 0) {
                /* Re-assert 0 in case auto-brightness nudged backlight */
                int cur = read_int_file(g_bl_node);
                if (cur > 0) {
                    g_saved_bl = cur;
                    if (g_saved_file) write_int_file(g_saved_file, g_saved_bl);
                    write_bl(0);
                }
                continue;
            }
            if (r < 0) {
                if (errno == EINTR) continue;
                break;
            }
            struct input_event ev[32];
            ssize_t n = read(fd, ev, sizeof(ev));
            if (n <= 0) continue;
            int count = (int)(n / (ssize_t)sizeof(struct input_event));
            for (int i = 0; i < count; i++) {
                if ((ev[i].type == EV_KEY && ev[i].code == BTN_TOUCH && ev[i].value == 1) ||
                    (ev[i].type == EV_ABS && ev[i].code == ABS_MT_TRACKING_ID && ev[i].value >= 0)) {
                    woke = 1;
                    break;
                }
            }
        }

        /* Wake screen immediately while STILL holding EVIOCGRAB */
        restore_bl();

        /* Swallow the rest of the wake tap until finger lifts (or 400ms quiet) */
        if (woke && !g_stop) {
            int lifted = 0;
            int quiet_rounds = 0;
            while (!g_stop && !lifted && quiet_rounds < 8) {
                struct pollfd pfd = { .fd = fd, .events = POLLIN };
                int r = poll(&pfd, 1, 50);
                if (r == 0) {
                    quiet_rounds++;
                    continue;
                }
                if (r < 0) break;
                quiet_rounds = 0;
                struct input_event ev[32];
                ssize_t n = read(fd, ev, sizeof(ev));
                if (n <= 0) continue;
                int count = (int)(n / (ssize_t)sizeof(struct input_event));
                for (int i = 0; i < count; i++) {
                    if ((ev[i].type == EV_KEY && ev[i].code == BTN_TOUCH && ev[i].value == 0) ||
                        (ev[i].type == EV_ABS && ev[i].code == ABS_MT_TRACKING_ID && ev[i].value == -1)) {
                        lifted = 1;
                        break;
                    }
                }
            }
        }

        if (grabbed) {
            (void)ioctl(fd, EVIOCGRAB, (void *)0);
        }
        close(fd);

        if (g_stop) break;

        /* 2. LIT STATE: monitor touchpanel WITHOUT grabbing until idle_sec of inactivity */
        fd = open(touch_dev, O_RDONLY | O_NONBLOCK);
        if (fd < 0) {
            sleep((unsigned int)idle_sec);
            continue;
        }
        drain_events(fd);
        while (!g_stop) {
            struct pollfd pfd = { .fd = fd, .events = POLLIN };
            int r = poll(&pfd, 1, idle_sec * 1000);
            if (r == 0) {
                /* Idle timeout reached -> return to BLACK state */
                break;
            }
            if (r < 0) {
                if (errno == EINTR) continue;
                break;
            }
            drain_events(fd);
        }
        close(fd);
    }

    restore_bl();
    return 0;
}
