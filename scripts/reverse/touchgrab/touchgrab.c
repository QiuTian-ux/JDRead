/*
 * touchgrab —— 独占抓取触摸设备，让系统收不到触摸事件
 *
 * 背景：设备刷机后触摸恢复，但插着 USB 充电时触摸屏疯狂发幽灵事件
 *      （6 秒 2904 条），导致自己画线、输入框乱码、界面无法操作。
 *
 * 原理：对 /dev/input/eventX 做 EVIOCGRAB 独占抓取后，
 *      输入子系统只把事件投给本进程，其他所有读者（InputManager）都收不到。
 *      本进程只读不处理，等于把这块设备"静音"。
 *      需要的权限只是对该设备节点的读写——shell 属于 input 组，因此**无需 root**。
 *
 * 停止：杀掉本进程即可立刻恢复触摸。
 * 用法：touchgrab [设备路径，默认 /dev/input/event1]
 */
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <fcntl.h>
#include <unistd.h>
#include <errno.h>
#include <signal.h>
#include <sys/ioctl.h>
#include <sys/types.h>
#include <sys/stat.h>
#include <linux/input.h>

static volatile int g_stop = 0;

static void on_sig(int s)
{
    (void)s;
    g_stop = 1;
}

int main(int argc, char **argv)
{
    const char *dev = (argc > 1) ? argv[1] : "/dev/input/event1";
    int fd, ret;
    char buf[4096];

    signal(SIGTERM, on_sig);
    signal(SIGINT, on_sig);

    fd = open(dev, O_RDONLY);
    if (fd < 0) {
        fprintf(stderr, "touchgrab: open(%s) failed: %s\n", dev, strerror(errno));
        return 1;
    }

    ret = ioctl(fd, EVIOCGRAB, (void *)1);
    if (ret < 0) {
        fprintf(stderr, "touchgrab: EVIOCGRAB(%s) failed: %s\n", dev, strerror(errno));
        close(fd);
        return 2;
    }

    fprintf(stderr, "touchgrab: grabbed %s, touch input muted\n", dev);
    fflush(stderr);

    /* 只读丢弃 */
    while (!g_stop) {
        ssize_t n = read(fd, buf, sizeof(buf));
        if (n < 0) {
            if (errno == EINTR)
                continue;
            break;
        }
    }

    ioctl(fd, EVIOCGRAB, (void *)0);
    close(fd);
    fprintf(stderr, "touchgrab: released %s\n", dev);
    return 0;
}
