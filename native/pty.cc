// A Linux process on a PTY of its own, for OpenLinux's terminal and desktop pages.
//
// Adapted from Droidmony's native/pty.cc (AGPL-3.0): everything that allocates or
// touches the JVM is done before forkpty(), because after fork only the calling
// thread survives in a program that has many threads.
#include <jni.h>
#include <errno.h>
#include <pty.h>
#include <signal.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/wait.h>
#include <unistd.h>

#define J(R, n) extern "C" __attribute__((visibility("default"))) R Java_org_openlinux_app_Pty_##n

static char **words(JNIEnv *e, jobjectArray a) {
    int n = e->GetArrayLength(a);
    char **r = (char **)calloc(n + 1, sizeof(char *));
    if (!r) return nullptr;
    for (int i = 0; i < n; i++) {
        jstring s = (jstring)e->GetObjectArrayElement(a, i);
        const char *p = e->GetStringUTFChars(s, nullptr);
        r[i] = strdup(p ? p : "");
        e->ReleaseStringUTFChars(s, p);
        e->DeleteLocalRef(s);
    }
    return r;
}

static void drop(char **w) {
    if (!w) return;
    for (char **p = w; *p; p++) free(*p);
    free(w);
}

// int open(String[] argv, String[] envp, int cols, int rows, int[] pidOut)
// Returns the PTY master fd (>= 0), or -errno.  Child's pid is stored in pidOut[0].
J(jint, open)(JNIEnv *e, jclass, jobjectArray command, jobjectArray environment,
              jint cols, jint rows, jintArray pidOut) {
    char **a = words(e, command), **v = words(e, environment);
    if (!a || !v) { drop(a); drop(v); return -ENOMEM; }
    struct winsize z;
    z.ws_row = (unsigned short)rows;
    z.ws_col = (unsigned short)cols;
    z.ws_xpixel = 0;
    z.ws_ypixel = 0;
    int fd = -1;
    pid_t p = forkpty(&fd, nullptr, nullptr, &z);
    if (p == 0) {
        sigset_t s;
        sigemptyset(&s);
        sigprocmask(SIG_SETMASK, &s, nullptr);
        for (int i = 1; i < 32; i++) signal(i, SIG_DFL);
        for (int i = 3; i < 1024; i++) close(i);
        execve(a[0], a, v);
        _exit(127);
    }
    int err = errno;
    drop(a);
    drop(v);
    if (p < 0) return -err;
    jint k = (jint)p;
    e->SetIntArrayRegion(pidOut, 0, 1, &k);
    return fd;
}

J(void, size)(JNIEnv *, jclass, jint fd, jint cols, jint rows) {
    struct winsize z;
    z.ws_row = (unsigned short)rows;
    z.ws_col = (unsigned short)cols;
    z.ws_xpixel = 0;
    z.ws_ypixel = 0;
    ioctl(fd, TIOCSWINSZ, &z);
}

J(void, reap)(JNIEnv *, jclass, jint pid) {
    if (pid > 0) waitpid(pid, nullptr, 0);
}

// Ends the whole process group: PRoot and every Linux process it traces live in it.
J(void, hang)(JNIEnv *, jclass, jint pid) {
    if (pid <= 0) return;
    kill(-pid, SIGHUP);
    kill(pid, SIGHUP);
    usleep(120000);
    kill(-pid, SIGKILL);
    kill(pid, SIGKILL);
}
